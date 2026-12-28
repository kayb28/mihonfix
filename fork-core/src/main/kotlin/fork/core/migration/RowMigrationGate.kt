package fork.core.migration

import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * Per-row migration exclusion (audit A, item 6): a row being migrated by
 * the bulk run cannot be migrated again by migrateNow (or vice versa),
 * and migrateNow cannot overlap itself. Pure JVM so the exclusion is
 * unit-testable; the ViewModel owns one instance for the whole list.
 */
class RowMigrationGate {
    private val inFlight: MutableSet<Long> =
        Collections.newSetFromMap(ConcurrentHashMap())

    /** True when this caller now owns the row; false when already busy. */
    fun tryAcquire(mangaId: Long): Boolean = inFlight.add(mangaId)

    fun release(mangaId: Long) {
        inFlight.remove(mangaId)
    }

    fun isBusy(mangaId: Long): Boolean = mangaId in inFlight
}
