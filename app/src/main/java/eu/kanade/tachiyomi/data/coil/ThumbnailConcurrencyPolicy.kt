package eu.kanade.tachiyomi.data.coil

import okhttp3.Call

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
 * (Cloudflare/referer chains ride along unchanged), one derived client per source
 * class, and the global client's own dispatcher NEVER touched (the downloader and the
 * library update pacing live on it and are INTOCABLE, R10).
 *
 * This evidence branch holds the CURRENT conduct (the OkHttp default, no derived
 * client) so the contract tests land RED by behavior; the fix lands them green on
 * perf/miniaturas.
 */
object ThumbnailConcurrencyPolicy {

    /**
     * The per-host ceiling for the DEDICATED cover dispatcher: bounded by the device's
     * cores (R12) — the F6's 8 cores get 8 in-flight cover downloads per host instead
     * of the incidental 5; a 4-core device still gets 8 (network I/O is not CPU work)
     * and nothing above 12 ever happens (techo R12, prudencia con los hosts de las
     * fuentes).
     */
    fun maxRequestsPerHost(cores: Int): Int = OKHTTP_DEFAULT_MAX_REQUESTS_PER_HOST

    /**
     * The call factory the cover fetcher uses for ONE source: a derived client with
     * the dedicated cover dispatcher when the base is an OkHttpClient (source clients
     * always are), cached per source class so the derivation happens once per source —
     * the base client and its dispatcher are returned untouched for anything else.
     */
    fun coverClientFor(base: Call.Factory, sourceClass: Class<*>?): Call.Factory = base

    companion object {
        /** OkHttp's incidental default — the conduct this fix replaces for covers. */
        const val OKHTTP_DEFAULT_MAX_REQUESTS_PER_HOST = 5

        /** The R12 ceiling: bounded parallelism, never an unbounded pool. */
        const val CEILING_MAX_REQUESTS_PER_HOST = 12
    }
}
