package fork.core.search

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Tests of the calm second pass's gate: only crowd failures (anti-bot solver, waits
 * and timeouts under the mass search's load) earn the retry — a failure that would
 * repeat identically in calm conditions never does.
 */
class SearchRescuePolicyTest {

    @Test
    fun `srp_1 the crowd failures are rescuable`() {
        SearchRescuePolicy.isRescuable(
            "eu.kanade.tachiyomi.network.interceptor.CloudflareBypassException",
            null,
        ) shouldBe true
        SearchRescuePolicy.isRescuable("java.net.SocketTimeoutException", "timeout") shouldBe true
        SearchRescuePolicy.isRescuable("java.io.IOException", "Fallo al evitar Cloudflare") shouldBe true
        SearchRescuePolicy.isRescuable("java.io.IOException", "Failed to bypass Cloudflare") shouldBe true
        SearchRescuePolicy.isRescuable(
            "java.io.IOException",
            "Timed out waiting for WebView after 20s",
        ) shouldBe true
    }

    @Test
    fun `srp_3 cloudflare failures earn one extra attempt, the rest earn one`() {
        SearchRescuePolicy.maxRescueAttempts(
            "eu.kanade.tachiyomi.network.interceptor.CloudflareBypassException",
            null,
        ) shouldBe 2
        SearchRescuePolicy.maxRescueAttempts("java.io.IOException", "Fallo al evitar Cloudflare") shouldBe 2
        SearchRescuePolicy.maxRescueAttempts("java.io.IOException", "Failed to bypass Cloudflare") shouldBe 2
        SearchRescuePolicy.maxRescueAttempts("java.net.SocketTimeoutException", "timeout") shouldBe 1
        SearchRescuePolicy.maxRescueAttempts(
            "java.io.IOException",
            "Timed out waiting for WebView after 20s",
        ) shouldBe 1
        SearchRescuePolicy.maxRescueAttempts("eu.kanade.tachiyomi.network.HttpException", "HTTP error 404") shouldBe 0
        SearchRescuePolicy.maxRescueAttempts("java.net.UnknownHostException", "Unable to resolve host") shouldBe 0
    }

    @Test
    fun `srp_2 failures that repeat in calm conditions are not rescuable`() {
        SearchRescuePolicy.isRescuable("eu.kanade.tachiyomi.network.HttpException", "HTTP error 404") shouldBe false
        SearchRescuePolicy.isRescuable("eu.kanade.tachiyomi.network.HttpException", "HTTP error 500") shouldBe false
        SearchRescuePolicy.isRescuable(
            "java.net.UnknownHostException",
            "Unable to resolve host \"dead.example\"",
        ) shouldBe false
        SearchRescuePolicy.isRescuable(
            "kotlinx.serialization.json.JsonDecodingException",
            "Unexpected JSON token at offset 0",
        ) shouldBe false
        SearchRescuePolicy.isRescuable("java.lang.NullPointerException", null) shouldBe false
        SearchRescuePolicy.isRescuable("java.io.IOException", "Open webview to refresh token") shouldBe false
    }

    @Test
    fun `srp_4 transient gateway failures are not rescuable since the 2027-01-01 reversion`() {
        // Rescuable between 2026-12-25 and 2027-01-01; the differential
        // diagnosis of the migrar-uno regression reverted the widening:
        // rescuing every gateway stumble re-ran whole pipelines in the
        // calm pass and stretched runs past ten minutes.
        SearchRescuePolicy.isRescuable("eu.kanade.tachiyomi.network.HttpException", "HTTP error 502") shouldBe false
        SearchRescuePolicy.isRescuable("eu.kanade.tachiyomi.network.HttpException", "HTTP error 503") shouldBe false
        SearchRescuePolicy.isRescuable("eu.kanade.tachiyomi.network.HttpException", "HTTP error 504") shouldBe false
        SearchRescuePolicy.isRescuable("eu.kanade.tachiyomi.network.HttpException", "HTTP error 522") shouldBe false
        SearchRescuePolicy.maxRescueAttempts("eu.kanade.tachiyomi.network.HttpException", "HTTP error 502") shouldBe 0
        SearchRescuePolicy.maxRescueAttempts("eu.kanade.tachiyomi.network.HttpException", "HTTP error 503") shouldBe 0
        SearchRescuePolicy.maxRescueAttempts("eu.kanade.tachiyomi.network.HttpException", "HTTP error 504") shouldBe 0
        SearchRescuePolicy.maxRescueAttempts("eu.kanade.tachiyomi.network.HttpException", "HTTP error 522") shouldBe 0
    }

    @Test
    fun `srp_6 generic timeouts are not rescuable since the 2027-01-01 reversion, socket timeouts are`() {
        // The owner's run of 2026-12-25 surfaced starved requests as generic
        // IOExceptions whose whole message is «timeout»; rescuing those was
        // the 2026-12-25 widening, reverted on 2027-01-01 — above all
        // because the per-source deadline's own TimeoutException («Source …
        // search timed out») counted as rescuable and bought every deadlined
        // source a full second pipeline in the calm pass.
        SearchRescuePolicy.isRescuable("java.io.IOException", "timeout") shouldBe false
        SearchRescuePolicy.maxRescueAttempts("java.io.IOException", "timeout") shouldBe 0
        SearchRescuePolicy.isRescuable("java.io.InterruptedIOException", "timeout") shouldBe false
        SearchRescuePolicy.maxRescueAttempts("java.io.InterruptedIOException", "timeout") shouldBe 0
        SearchRescuePolicy.isRescuable("java.util.concurrent.TimeoutException", null) shouldBe false
        SearchRescuePolicy.isRescuable(
            "java.util.concurrent.TimeoutException",
            "Source 123 search timed out",
        ) shouldBe false
        // The fork.87 gate: a real socket timeout still earns its retry
        SearchRescuePolicy.isRescuable("java.net.SocketTimeoutException", "Read timed out") shouldBe true
        SearchRescuePolicy.maxRescueAttempts("java.net.SocketTimeoutException", "Read timed out") shouldBe 1
    }

    @Test
    fun `srp_7 io failures that are not timeouts stay not rescuable`() {
        SearchRescuePolicy.isRescuable("java.io.IOException", "Canceled") shouldBe false
        SearchRescuePolicy.isRescuable("java.io.IOException", null) shouldBe false
        SearchRescuePolicy.isRescuable("java.io.InterruptedIOException", "Thread interrupted") shouldBe false
        SearchRescuePolicy.maxRescueAttempts("java.io.IOException", "Connection reset") shouldBe 0
    }

    @Test
    fun `srp_5 other http errors and other classes stay not rescuable`() {
        SearchRescuePolicy.isRescuable("eu.kanade.tachiyomi.network.HttpException", "HTTP error 500") shouldBe false
        SearchRescuePolicy.maxRescueAttempts("eu.kanade.tachiyomi.network.HttpException", "HTTP error 500") shouldBe 0
        SearchRescuePolicy.maxRescueAttempts("eu.kanade.tachiyomi.network.HttpException", "HTTP error 404") shouldBe 0
        SearchRescuePolicy.isRescuable("eu.kanade.tachiyomi.network.HttpException", null) shouldBe false
        SearchRescuePolicy.isRescuable("eu.kanade.tachiyomi.network.HttpException", "Connection reset") shouldBe false
        SearchRescuePolicy.isRescuable("eu.kanade.tachiyomi.network.HttpException", "HTTP error 520") shouldBe false
        SearchRescuePolicy.isRescuable("eu.kanade.tachiyomi.network.HttpException", "HTTP error 521") shouldBe false
        SearchRescuePolicy.isRescuable("eu.kanade.tachiyomi.network.HttpException", "HTTP error 523") shouldBe false
        SearchRescuePolicy.isRescuable("eu.kanade.tachiyomi.network.HttpException", "HTTP error 524") shouldBe false
        SearchRescuePolicy.isRescuable("eu.kanade.tachiyomi.network.HttpException", "HTTP error 525") shouldBe false
        SearchRescuePolicy.isRescuable("java.io.IOException", "HTTP error 502") shouldBe false
        SearchRescuePolicy.isRescuable("java.io.IOException", "HTTP error 522") shouldBe false
        SearchRescuePolicy.isRescuable("java.lang.IllegalStateException", "HTTP error 502") shouldBe false
    }
}
