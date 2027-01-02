package eu.kanade.tachiyomi.data.coil

import io.kotest.matchers.shouldBe
import okhttp3.Call
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Test

/**
 * P5 serie roja (evidence/miniatures-red — ORDEN CONSOLIDADA ÚNICA Prioridad 5,
 * ORDEN COMPLEMENTARIA §1): the cover concurrency contract. [V ancla] the global
 * OkHttp client never configures a Dispatcher (NetworkHelper.kt:39-81), so every
 * source client derives the default 5-per-host and a one-source library queues its
 * covers 5 at a time — the V11 protocol's placeholders still pending at ~5 s. The
 * contract: a DEDICATED cover dispatcher bounded by the cores (R12), derived clients
 * that keep EVERY source interceptor (Cloudflare/referer chains ride along), one
 * derived client per source class, and the global client's dispatcher NEVER touched
 * (downloader + pacing live there, R10).
 *
 * Cada test usa SU PROPIA clase de fuente (la cache de clients derivados es global
 * al object y vive toda la JVM de tests — claves únicas por test = cero pisado, sin
 * depender del orden de métodos de JUnit).
 */
class ThumbnailConcurrencyPolicyTest {

    // ------------------------------------------------------- the R12-bounded ceiling

    @Test
    fun `the F6's 8 cores get 8 per-host cover slots - a real improvement over the incidental 5`() {
        ThumbnailConcurrencyPolicy.maxRequestsPerHost(8) shouldBe 8
    }

    @Test
    fun `the ceiling never drops below the OkHttp default and never exceeds the R12 12`() {
        for (cores in 1..32) {
            val ceiling = ThumbnailConcurrencyPolicy.maxRequestsPerHost(cores)
            (ceiling >= ThumbnailConcurrencyPolicy.OKHTTP_DEFAULT_MAX_REQUESTS_PER_HOST) shouldBe true
            (ceiling <= ThumbnailConcurrencyPolicy.CEILING_MAX_REQUESTS_PER_HOST) shouldBe true
        }
    }

    // ------------------------------------------------------- the derived cover client

    @Test
    fun `the derived client for a source rides the dedicated ceiling, keeps EVERY interceptor and caches by class`() {
        val marker = object : Interceptor {
            override fun intercept(chain: Interceptor.Chain) = chain.proceed(chain.request())
        }
        val base = OkHttpClient.Builder()
            .addInterceptor(marker)
            .build()
        val derived = ThumbnailConcurrencyPolicy.coverClientFor(base, DerivedSource::class.java)

        (derived is OkHttpClient) shouldBe true
        val expected = ThumbnailConcurrencyPolicy.maxRequestsPerHost(
            Runtime.getRuntime().availableProcessors(),
        )
        (derived as OkHttpClient).dispatcher.maxRequestsPerHost shouldBe expected
        derived.interceptors.contains(marker) shouldBe true
        // the derivation happens ONCE per source class, not per cover request
        (ThumbnailConcurrencyPolicy.coverClientFor(base, DerivedSource::class.java) === derived) shouldBe true
        (derived === base) shouldBe false
    }

    @Test
    fun `the base client's own dispatcher is NEVER touched - the downloader and pacing live there`() {
        val base = OkHttpClient()
        ThumbnailConcurrencyPolicy.coverClientFor(base, UntouchedSource::class.java)
        base.dispatcher.maxRequestsPerHost shouldBe OkHttpClient().dispatcher.maxRequestsPerHost
    }

    @Test
    fun `a different source class gets a DIFFERENT derived client`() {
        val base = OkHttpClient()
        val a = ThumbnailConcurrencyPolicy.coverClientFor(base, CacheSourceA::class.java)
        val b = ThumbnailConcurrencyPolicy.coverClientFor(base, CacheSourceB::class.java)
        (a === b) shouldBe false
    }

    @Test
    fun `a non-OkHttp call factory passes through untouched`() {
        val client = OkHttpClient()
        val factory = object : Call.Factory {
            override fun newCall(request: okhttp3.Request): Call = client.newCall(request)
        }
        val out = ThumbnailConcurrencyPolicy.coverClientFor(factory, null)
        (out === factory) shouldBe true
    }

    @Test
    fun `a recreated base for the same source class is adopted instead of serving the stale derived client`() {
        val markerA = object : Interceptor {
            override fun intercept(chain: Interceptor.Chain) = chain.proceed(chain.request())
        }
        val markerB = object : Interceptor {
            override fun intercept(chain: Interceptor.Chain) = chain.proceed(chain.request())
        }
        val baseA = OkHttpClient.Builder().addInterceptor(markerA).build()
        val baseB = OkHttpClient.Builder().addInterceptor(markerB).build()

        val first = ThumbnailConcurrencyPolicy.coverClientFor(baseA, RebuiltSource::class.java) as OkHttpClient
        first.interceptors.contains(markerA) shouldBe true
        // Same base instance: the derivation is still cached.
        (ThumbnailConcurrencyPolicy.coverClientFor(baseA, RebuiltSource::class.java) === first) shouldBe true

        // A29-6: a different base instance for the same class rebuilds the entry.
        val second = ThumbnailConcurrencyPolicy.coverClientFor(baseB, RebuiltSource::class.java) as OkHttpClient
        (second === first) shouldBe false
        second.interceptors.contains(markerB) shouldBe true
        second.interceptors.contains(markerA) shouldBe false
    }

    /** Fixture classes: each test derives for its OWN source class — the policy's cache is global. */
    private class DerivedSource

    private class RebuiltSource

    private class UntouchedSource

    private class CacheSourceA

    private class CacheSourceB
}

/**
 * Bloque H (alto 3 y bajo 18): la caché de clientes derivados es acotada con
 * expulsión LRU y el dispatcher de portadas tiene cota TOTAL de peticiones.
 */
class ThumbnailConcurrencyBloqueHTest {

    private fun factory(): Call.Factory {
        val client = OkHttpClient()
        return object : Call.Factory {
            override fun newCall(request: okhttp3.Request): Call = client.newCall(request)
        }
    }

    @Test
    fun `the derived client cache never grows past its bound and evicts the least recently used`() {
        val cache = DerivedCoverClientCache(maxSize = 2)
        val a = cache.getOrPut(String::class.java) { factory() }
        cache.getOrPut(Int::class.java) { factory() }
        // Reusing A makes it the most recent: inserting a third evicts Int, not A.
        (cache.getOrPut(String::class.java) { factory() } === a) shouldBe true
        cache.getOrPut(Long::class.java) { factory() }
        cache.size() shouldBe 2
        (cache.getOrPut(String::class.java) { factory() } === a) shouldBe true
    }

    @Test
    fun `the base-aware cache rebuilds when the base changes and reuses while it is the same instance`() {
        val cache = DerivedCoverClientCache(maxSize = 2)
        val baseA = factory()
        val baseB = factory()
        val first = cache.getOrPut(String::class.java, baseA) { factory() }
        (cache.getOrPut(String::class.java, baseA) { factory() } === first) shouldBe true
        val rebuilt = cache.getOrPut(String::class.java, baseB) { factory() }
        (rebuilt === first) shouldBe false
        cache.size() shouldBe 1
    }

    @Test
    fun `the total request ceiling is the per-host ceiling times the bounded host count`() {
        ThumbnailConcurrencyPolicy.maxRequests(8) shouldBe
            ThumbnailConcurrencyPolicy.maxRequestsPerHost(8) *
            ThumbnailConcurrencyPolicy.HOSTS_AT_FULL_SLOTS
        // And it never exceeds OkHttp's own total default of 64.
        (ThumbnailConcurrencyPolicy.maxRequests(32) <= 64) shouldBe true
    }

    @Test
    fun `the dedicated dispatcher carries the total ceiling`() {
        val base = OkHttpClient()
        val derived = ThumbnailConcurrencyPolicy.coverClientFor(base, DispatcherSource::class.java) as OkHttpClient
        val expected = ThumbnailConcurrencyPolicy.maxRequests(Runtime.getRuntime().availableProcessors())
        derived.dispatcher.maxRequests shouldBe expected
    }

    private class DispatcherSource
}
