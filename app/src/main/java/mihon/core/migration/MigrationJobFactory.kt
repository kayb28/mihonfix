package mihon.core.migration

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat

class MigrationJobFactory(
    private val migrationContext: MigrationContext,
    private val scope: CoroutineScope,
) {

    fun create(migrations: List<Migration>): Deferred<Boolean> = with(scope) {
        async {
            var allSucceeded = true
            for (migration in migrations.sortedBy { it.version }) {
                if (!runMigration(migration)) {
                    allSucceeded = false
                }
            }
            allSucceeded
        }
    }

    private suspend fun runMigration(migration: Migration): Boolean {
        if (migrationContext.dryrun) {
            logcat {
                "(Dry-run) Running migration: { name = ${migration::class.simpleName}, version = ${migration.version} }"
            }
            return true
        }

        logcat {
            "Running migration: { name = ${migration::class.simpleName}, version = ${migration.version} }"
        }
        // A failure would cancel the rest of the chain and leave the app waiting on it for good
        return try {
            migration(migrationContext)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) {
                "Migration failed: { name = ${migration::class.simpleName}, version = ${migration.version} }"
            }
            false
        }
    }
}
