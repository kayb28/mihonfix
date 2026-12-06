package eu.kanade.tachiyomi.data.coil

import okhttp3.Call
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap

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
    fun maxRequestsPerHost(cores: Int): Int = cores.coerceIn(FLOOR, CEILING)

    /**
     * The call factory the cover fetcher uses for ONE source: a derived client with
     * the dedicated cover dispatcher when the base is an OkHttpClient (source clients
     * always are), cached per source class so the derivation happens once per source —
     * the base client and its dispatcher are returned untouched for anything else.
     */
    fun coverClientFor(base: Call.Factory, sourceClass: Class<*>?): Call.Factory {
        val client = base as? OkHttpClient ?: return base
        val key = sourceClass ?: GLOBAL_FALLBACK_KEY
        return derivedClients.computeIfAbsent(key) {
            client.newBuilder()
                .dispatcher(coverDispatcher)
                .build()
        }
    }

    /**
     * ONE dispatcher for ALL cover downloads: created once (the core count is stable),
     * ceiling from [maxRequestsPerHost]. The global client's dispatcher is a different
     * instance — its queue (downloader, library update pacing, link repair) is untouched.
     */
    private val coverDispatcher: Dispatcher by lazy {
        Dispatcher().apply {
            maxRequestsPerHost = maxRequestsPerHost(Runtime.getRuntime().availableProcessors())
        }
    }

    private val derivedClients = ConcurrentHashMap<Class<*>, Call.Factory>()

    companion object {
        /** OkHttp's incidental default — the conduct this fix replaces for covers. */
        const val OKHTTP_DEFAULT_MAX_REQUESTS_PER_HOST = 5

        /** The floor: an improvement over the incidental 5 on every device. */
        const val FLOOR = 8

        /** The R12 ceiling: bounded parallelism, never an unbounded pool. */
        const val CEILING_MAX_REQUESTS_PER_HOST = 12

        /** Key for cover sources without a specific source class (the raw global client). */
        private val GLOBAL_FALLBACK_KEY = Call.Factory::class.java
    }
}
