package mihon.data.database

import java.io.File

/**
 * AUD20-#14 (auditoría consolidada de 20 áreas, alto 14): last-good file
 * backup of the SQLite database.
 *
 * Before this, a failed schema migration left the app unrecoverable:
 * [mihon.domain.database.repository.DatabaseRepository.awaitOpen] crashes on
 * purpose (see MainActivity), the same migration ran again on the next
 * launch, and there was no copy of the database to fall back to — a crash
 * loop with the user's library at stake.
 *
 * The contract kept here is deliberately small and file-level only:
 * - [refreshLastGood] runs BEFORE the driver opens/migrates the database.
 *   The current file set (db + `-wal` + `-shm`) replaces the backup ONLY if
 *   the current database passes the caller's integrity check, and the copy
 *   is itself re-checked: a copy that fails is deleted, never kept as
 *   "last good". One generation is kept — the previous backup is replaced.
 * - [restoreLastGood] puts the backup set back in place of the live one.
 *
 * The integrity probe is injected so this object stays plain `java.io`:
 * the caller (DatabaseBindings) probes with the framework SQLite reader.
 */
internal object DatabaseBackup {

    private const val BACKUP_SUFFIX = ".last-good"

    fun backupFileFor(dbFile: File): File = File(dbFile.parentFile, dbFile.name + BACKUP_SUFFIX)

    fun hasLastGood(dbFile: File): Boolean = backupFileFor(dbFile).exists()

    /**
     * Replaces the last-good backup with the current database file set if —
     * and only if — the current database passes [integrityOk]. Returns true
     * when the backup now holds a verified copy of the current database.
     */
    fun refreshLastGood(dbFile: File, integrityOk: (File) -> Boolean): Boolean {
        if (!dbFile.exists() || !integrityOk(dbFile)) return false
        val backup = backupFileFor(dbFile)
        copySet(from = dbFile, to = backup)
        if (!integrityOk(backup)) {
            deleteSet(backup)
            return false
        }
        return true
    }

    /**
     * Restores the last-good backup over the live database file set.
     * Returns false when there is no backup to restore.
     */
    fun restoreLastGood(dbFile: File): Boolean {
        if (!hasLastGood(dbFile)) return false
        copySet(from = backupFileFor(dbFile), to = dbFile)
        return dbFile.exists()
    }

    /** The database file plus its WAL sidecars, in matching order. */
    private fun members(file: File): List<File> =
        listOf(file, File(file.path + "-wal"), File(file.path + "-shm"))

    private fun copySet(from: File, to: File) {
        members(from).zip(members(to)).forEach { (source, target) ->
            if (source.exists()) {
                source.copyTo(target, overwrite = true)
            } else {
                // No stale sidecar may survive next to a newer main file.
                target.delete()
            }
        }
    }

    private fun deleteSet(file: File) {
        members(file).forEach { it.delete() }
    }
}
