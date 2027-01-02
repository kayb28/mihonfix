package tachiyomi.data

import android.app.ActivityManager
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.core.content.getSystemService
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import com.eygraber.sqldelight.androidx.driver.AndroidxSqliteConcurrencyModel.MultipleReadersSingleWriter
import com.eygraber.sqldelight.androidx.driver.AndroidxSqliteConfiguration
import com.eygraber.sqldelight.androidx.driver.AndroidxSqliteConnectionFactory
import com.eygraber.sqldelight.androidx.driver.AndroidxSqliteDatabaseType
import com.eygraber.sqldelight.androidx.driver.AndroidxSqliteDriver
import com.eygraber.sqldelight.androidx.driver.FileProvider
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.runBlocking
import mihon.data.database.DatabaseBackup
import mihon.data.database.DatabaseRepositoryImpl
import java.io.File

@ContributesTo(AppScope::class)
@BindingContainer
object DatabaseBindings {

    private const val DATABASE_NAME = "tachiyomi.db"

    /**
     * AUD20-#14: the database is guarded by a last-good file backup
     * ([DatabaseBackup]). The current file is snapshotted BEFORE the driver
     * opens/migrates it; the first driver then opens eagerly so a failed
     * migration or a failed post-migration integrity check restores the
     * backup and reopens on it, instead of leaving the app in the
     * crash-on-purpose loop of `awaitOpen` with no way back. The driver
     * handed out is always a fresh one: verifying reads the file with the
     * framework reader, which requires the bundled driver to be closed.
     */
    @Provides
    @SingleIn(AppScope::class)
    fun providesSqlDriver(context: Context, databaseRepository: DatabaseRepositoryImpl): SqlDriver {
        val dbFile = context.getDatabasePath(DATABASE_NAME)
        DatabaseBackup.refreshLastGood(dbFile, ::isIntegrityOk)
        if (openMigrateAndCheck(context, databaseRepository, dbFile)) {
            return createDriver(context, databaseRepository)
        }
        if (DatabaseBackup.restoreLastGood(dbFile)) {
            // One rescue attempt per launch: the restored copy is opened and
            // migrated, but its result is not re-checked — if it also fails,
            // the error surfaces through awaitOpen exactly as it did before
            // this rescue existed. The file on disk is the last-good copy,
            // never a half-migrated one.
            openMigrateAndCheck(context, databaseRepository, dbFile)
        }
        return createDriver(context, databaseRepository)
    }

    /**
     * Opens (creating/migrating as needed) with a throwaway driver, closes
     * it, and reports whether the database file then passes its integrity
     * check. The probe query is the same one `awaitOpen` runs.
     */
    private fun openMigrateAndCheck(
        context: Context,
        databaseRepository: DatabaseRepositoryImpl,
        dbFile: File,
    ): Boolean {
        val driver = createDriver(context, databaseRepository)
        val opened = try {
            runBlocking {
                driver.executeQuery(null, "SELECT 1", { QueryResult.Value(Unit) }, 0).await()
            }
            true
        } catch (e: Exception) {
            false
        }
        runCatching { driver.close() }
        return opened && isIntegrityOk(dbFile)
    }

    /**
     * Framework integrity probe of a database file that no bundled-driver
     * connection currently holds. A file that cannot even be opened counts
     * as not verified — never as good.
     */
    private fun isIntegrityOk(dbFile: File): Boolean {
        if (!dbFile.exists()) return false
        return try {
            SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY)
                .use { it.isDatabaseIntegrityOk }
        } catch (e: Exception) {
            false
        }
    }

    /**
     * WAL on every device, so a write never blocks reads. Low-RAM devices get one reader instead of four, since each
     * connection keeps its own page cache.
     */
    private fun createDriver(context: Context, databaseRepository: DatabaseRepositoryImpl): SqlDriver {
        val isLowRam = context.getSystemService<ActivityManager>()?.isLowRamDevice == true
        return AndroidxSqliteDriver(
            connectionFactory = object : AndroidxSqliteConnectionFactory {
                override val driver: SQLiteDriver = BundledSQLiteDriver()

                override fun createConnection(name: String): SQLiteConnection {
                    return driver.open(name).apply {
                        execSQL("PRAGMA busy_timeout = 3000")
                    }
                }
            },
            databaseType = AndroidxSqliteDatabaseType.FileProvider(context, DATABASE_NAME),
            schema = Database.Schema,
            configuration = AndroidxSqliteConfiguration(
                isForeignKeyConstraintsEnabled = true,
                concurrencyModel = MultipleReadersSingleWriter(isWal = true, walCount = if (isLowRam) 1 else 4),
            ),
            // Runs before the driver compares the schema version, and onOpen once the schema is ready
            onConfigure = {
                val version = executePragmaQuery("user_version", { QueryResult.Value(it.apply { next() }.getLong(0)) })
                databaseRepository.isMigrating.value = version in 1..<Database.Schema.version
            },
            onOpen = {
                databaseRepository.isMigrating.value = false
            },
        )
    }

    @Provides
    @SingleIn(AppScope::class)
    fun providesDatabase(driver: SqlDriver): Database {
        return Database(
            driver = driver,
            historyAdapter = History.Adapter(
                read_atAdapter = InstantColumnAdapter,
            ),
            mangaAdapter = Manga.Adapter(
                remote_genreAdapter = StringListColumnAdapter,
                remote_update_strategyAdapter = UpdateStrategyColumnAdapter,
                remote_memoAdapter = MemoColumnAdapter,
                user_favorite_atAdapter = InstantColumnAdapter,
                state_chapter_last_updateAdapter = InstantColumnAdapter,
                state_chapter_next_updateAdapter = InstantColumnAdapter,
                state_cover_last_modifiedAdapter = InstantColumnAdapter,
            ),
            chapterAdapter = Chapter.Adapter(
                remote_date_uploadAdapter = InstantColumnAdapter,
                remote_memoAdapter = MemoColumnAdapter,
                user_last_page_readAdapter = IntColumnAdapter,
                state_date_fetchAdapter = InstantColumnAdapter,
            ),
            manga_trackAdapter = Manga_track.Adapter(
                start_dateAdapter = InstantColumnAdapter,
                finish_dateAdapter = InstantColumnAdapter,
            ),
        )
    }
}
