package eu.kanade.tachiyomi.data.coil

import okhttp3.Call
import okhttp3.Dispatcher
import okhttp3.OkHttpClient

/**
 * P5 «MINIATURAS: medir y acelerar» (ORDEN CONSOLIDADA ÚNICA, Prioridad 5, ORDEN
 * COMPLEMENTARIA §1 ejecución continua): the pure decisions for the library cover
 * downloads' concurrency, JVM-testable.
 *
 * Diagnosis [V ancla]: the whole cover download chain is healthy (MangaCoverFetcher
 * dedupes per key and serves 3 cache levels; the fork decoder samples to the target
 * size; Coil's memory cache is standard) EXCEPT one incidental knot: the global OkHttp
 * client never configures a [Dispatcher] (NetworkHelper.clientBuilder, core/common/.../
 * NetworkHelper.kt:39-81), so downloads ride the OkHttp default of 5 concurrent
 * requests PER HOST — a library of one embedded source queues its 50 covers 5 at a
 * time (the V11 protocol's placeholders still pending at ~5 s).
 *
 * The order's §2 fix shape: bounded thumbnail download concurrency (R12 ceiling) —
 * a DEDICATED cover dispatcher, derived clients that keep every source interceptor
 * (Cloudflare/referer chains ride along unchanged via newBuilder), one derived client
 * per source class, and the global client's own dispatcher NEVER touched (the
 * downloader and the library update pacing live on it and are INTOCABLE, R10).
 * The cover fetcher is the only caller; network I/O is not CPU work, so the floor
 * rides above the core count for small devices while the ceiling stays fixed at 12.
 */
object ThumbnailConcurrencyPolicy {

    /** The per-host ceiling for the DEDICATED cover dispatcher: bounded by [CEILING]. */
    fun maxRequestsPerHost(cores: Int): Int = cores.coerceIn(FLOOR, CEILING_MAX_REQUESTS_PER_HOST)

    /**
     * The TOTAL ceiling for the dedicated cover dispatcher, all hosts summed:
     * the per-host ceiling times a bounded number of hosts at full slots. Without
     * it, a library spanning many hosts could queue the per-host ceiling times
     * every host at once (OkHttp's own total default is 64; this stays below it).
     */
    fun maxRequests(cores: Int): Int = maxRequestsPerHost(cores) * HOSTS_AT_FULL_SLOTS

    /**
     * The call factory the cover fetcher uses for ONE source: a derived client with
     * the dedicated cover dispatcher when the base is an OkHttpClient (source clients
     * always are), cached per source class so the derivation happens once per source —
     * the base client and its dispatcher are returned untouched for anything else.
     * The cache is BOUNDED with LRU eviction: an unbounded one retained every source
     * class (and its extension classloader) for the whole process lifetime.
     */
    fun coverClientFor(base: Call.Factory, sourceClass: Class<*>?): Call.Factory {
        val client = base as? OkHttpClient ?: return base
        val key = sourceClass ?: GLOBAL_FALLBACK_KEY
        // A29-6: the cached derivation is only reused while the base is the
        // same instance it was derived from; a recreated base (new
        // interceptors/state) is adopted by rebuilding the derived client.
        return derivedClients.getOrPut(key, client) {
            client.newBuilder()
                .dispatcher(coverDispatcher)
                .build()
        }
    }

    /**
     * ONE dispatcher for ALL cover downloads: created once (the core count is stable),
     * ceilings from [maxRequestsPerHost] and [maxRequests]. The global client's
     * dispatcher is a different instance — its queue (downloader, library update
     * pacing, link repair) is untouched.
     */
    private val coverDispatcher: Dispatcher by lazy {
        val cores = Runtime.getRuntime().availableProcessors()
        Dispatcher().apply {
            maxRequests = maxRequests(cores)
            maxRequestsPerHost = maxRequestsPerHost(cores)
        }
    }

    private val derivedClients = DerivedCoverClientCache(MAX_DERIVED_CLIENTS)

    /** OkHttp's incidental default — the conduct this fix replaces for covers. */
    const val OKHTTP_DEFAULT_MAX_REQUESTS_PER_HOST = 5

    /** The floor: an improvement over the incidental 5 on every device. */
    const val FLOOR = 8

    /** The R12 ceiling: bounded parallelism, never an unbounded pool. */
    const val CEILING_MAX_REQUESTS_PER_HOST = 12

    /** Hosts that can sit at the full per-host ceiling inside the total ceiling. */
    const val HOSTS_AT_FULL_SLOTS = 4

    /** Bound of the derived-client cache: beyond it, the least recently used goes. */
    const val MAX_DERIVED_CLIENTS = 32

    /** Key for cover sources without a specific source class (the raw global client). */
    private val GLOBAL_FALLBACK_KEY = Call.Factory::class.java
}

/**
 * Bounded LRU cache of derived cover clients, keyed by source class. Access-ordered:
 * deriving or reusing a client marks it recent; inserting beyond [maxSize] evicts
 * the least recently used entry, so dead source classes (and their extension
 * classloaders) are released instead of retained for the process lifetime.
 */
class DerivedCoverClientCache(private val maxSize: Int) {

    /** A derived client together with the base instance it was derived from. */
    private class Entry(val base: Call.Factory?, val client: Call.Factory)

    private val clients = object : LinkedHashMap<Class<*>, Entry>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<Class<*>, Entry>,
        ): Boolean = size > maxSize
    }

    fun getOrPut(key: Class<*>, create: () -> Call.Factory): Call.Factory {
        return synchronized(clients) {
            clients[key]?.client ?: create().also { clients[key] = Entry(null, it) }
        }
    }

    /**
     * Like [getOrPut], but the cached client is only reused while it was
     * derived from this exact [base] instance; a different base rebuilds the
     * entry in place (the LRU bound still applies).
     */
    fun getOrPut(key: Class<*>, base: Call.Factory, create: () -> Call.Factory): Call.Factory {
        return synchronized(clients) {
            val existing = clients[key]
            if (existing != null && existing.base === base) {
                existing.client
            } else {
                create().also { clients[key] = Entry(base, it) }
            }
        }
    }

    fun size(): Int = synchronized(clients) { clients.size }
}
