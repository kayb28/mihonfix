package fork.core.migration

import java.util.concurrent.atomic.AtomicBoolean

/**
 * A-2 (PAQUETE-MIGRACION-A): one-shot run gate for migration launches.
 *
 * Two races it closes:
 * - Bulk run: cancelling used to null the job handle immediately, so a new
 *   run could start while the cancelled one was still unwinding (both
 *   migrating the same entries). With the gate, cancel does NOT release:
 *   only the run's own finally releases, after it has fully unwound.
 * - Migration dialog: a double tap launched two migrations because
 *   `isMigrating` was set without a compare-and-set check. The second
 *   [tryAcquire] fails and launches nothing.
 *
 * Pure JVM (AtomicBoolean only) so the concurrency contract is unit
 * testable without Android, per ADR-001.
 */
class MigrationRunGate {

    private val held = AtomicBoolean(false)

    /** True for exactly one caller until [release]; false for everyone else. */
    fun tryAcquire(): Boolean = held.compareAndSet(false, true)

    /** Releases the gate. Only the run that acquired it may call this, in its finally. */
    fun release() {
        held.set(false)
    }

    val isHeld: Boolean
        get() = held.get()
}
