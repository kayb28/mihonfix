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

    /** Fixture classes: each test derives for its OWN source class — the policy's cache is global. */
    private class DerivedSource

    private class UntouchedSource

    private class CacheSourceA

    private class CacheSourceB
}
