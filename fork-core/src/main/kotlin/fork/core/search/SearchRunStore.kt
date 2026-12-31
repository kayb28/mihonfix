package fork.core.search

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * A-5 (PAQUETE-MIGRACION-A): one search run's result store, isolated by
 * run token. Beginning a run empties the store and issues a fresh token;
 * sealing ends the run's write window. A late or cancelled previous run
 * holds an old token, so its writes are refused instead of contaminating
 * the next search — the failure the audit found in SearchViewModel,
 * where a cancelled search and an unguarded refresh wrote into whatever
 * run happened to be current.
 *
 * The one deliberate exception is [putHealing]: the user-initiated
 * refresh of a visited source heals the CURRENT run's list after it
 * sealed, so it may write while its token is still the current one —
 * but never into a newer run.
 */
class SearchRunStore<K, V> {
    private val lock = Any()
    private val entries = ConcurrentHashMap<K, V>()
    private val currentToken = AtomicLong(0L)

    @Volatile
    private var sealed = true

    /** Start a run: empty store, fresh token, write window open. */
    fun beginRun(): Long = synchronized(lock) {
        val token = currentToken.incrementAndGet()
        entries.clear()
        sealed = false
        token
    }

    /** The token of the run currently owning the store. */
    fun currentToken(): Long = currentToken.get()

    /** True while [token] is the current run and its window is open. */
    fun isWritable(token: Long): Boolean = token == currentToken.get() && !sealed

    /** Write from the run itself; refused for old tokens and after seal. */
    fun put(token: Long, key: K, value: V): Boolean = synchronized(lock) {
        if (!isWritable(token)) {
            false
        } else {
            entries[key] = value
            true
        }
    }

    /**
     * Write from the visited-source healing refresh: allowed after seal
     * (it repairs the current run's list) but only while [token] is
     * still the current run.
     */
    fun putHealing(token: Long, key: K, value: V): Boolean = synchronized(lock) {
        if (token != currentToken.get()) {
            false
        } else {
            entries[key] = value
            true
        }
    }

    /** Close the run's write window. Old-token seals do nothing. */
    fun seal(token: Long) {
        synchronized(lock) {
            if (token == currentToken.get()) sealed = true
        }
    }

    fun get(key: K): V? = entries[key]

    fun values(): List<V> = entries.values.toList()

    fun isEmpty(): Boolean = entries.isEmpty()
}
