package fork.core.migration

import java.util.concurrent.ConcurrentHashMap

/**
 * Per-row migration exclusion (audit A, item 6): a row being migrated by
 * the bulk run cannot be migrated again by migrateNow (or vice versa),
 * and migrateNow cannot overlap itself. Pure JVM so the exclusion is
 * unit-testable; the ViewModel owns one instance for the whole list.
 *
 * A29-23: ownership is explicit. [tryAcquire] returns a [Lease] token and
 * [release] only frees the row when presented with that exact lease, so a
 * duplicate or foreign release can no longer free another caller's row.
 */
class RowMigrationGate {
    private val owners = ConcurrentHashMap<Long, Any>()

    /** Ownership token for one acquired row; only its holder can release it. */
    class Lease internal constructor(
        val mangaId: Long,
        internal val token: Any,
    )

    /** The lease when this caller now owns the row; null when already busy. */
    fun tryAcquire(mangaId: Long): Lease? {
        val token = Any()
        return if (owners.putIfAbsent(mangaId, token) == null) Lease(mangaId, token) else null
    }

    /** True only when [lease] is the current owner and the row was freed. */
    fun release(lease: Lease): Boolean = owners.remove(lease.mangaId, lease.token)

    fun isBusy(mangaId: Long): Boolean = owners.containsKey(mangaId)
}
