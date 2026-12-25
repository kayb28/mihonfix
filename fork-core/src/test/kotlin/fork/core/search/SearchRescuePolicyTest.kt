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
    fun `srp_4 transient gateway failures are rescuable with one attempt`() {
        SearchRescuePolicy.isRescuable("eu.kanade.tachiyomi.network.HttpException", "HTTP error 502") shouldBe true
        SearchRescuePolicy.isRescuable("eu.kanade.tachiyomi.network.HttpException", "HTTP error 503") shouldBe true
        SearchRescuePolicy.isRescuable("eu.kanade.tachiyomi.network.HttpException", "HTTP error 504") shouldBe true
        SearchRescuePolicy.isRescuable("eu.kanade.tachiyomi.network.HttpException", "HTTP error 522") shouldBe true
        SearchRescuePolicy.maxRescueAttempts("eu.kanade.tachiyomi.network.HttpException", "HTTP error 502") shouldBe 1
        SearchRescuePolicy.maxRescueAttempts("eu.kanade.tachiyomi.network.HttpException", "HTTP error 503") shouldBe 1
        SearchRescuePolicy.maxRescueAttempts("eu.kanade.tachiyomi.network.HttpException", "HTTP error 504") shouldBe 1
        SearchRescuePolicy.maxRescueAttempts("eu.kanade.tachiyomi.network.HttpException", "HTTP error 522") shouldBe 1
    }

    @Test
    fun `srp_6 generic timeouts are rescuable with one attempt`() {
        // The owner's run of 2026-12-25: starved requests surfacing as generic
        // IOExceptions whose whole message is «timeout» (Ahri Gallery, Manhuarm, Niadd)
        SearchRescuePolicy.isRescuable("java.io.IOException", "timeout") shouldBe true
        SearchRescuePolicy.maxRescueAttempts("java.io.IOException", "timeout") shouldBe 1
        // …and as an InterruptedIOException carrying the same message (Biblio Panda)
        SearchRescuePolicy.isRescuable("java.io.InterruptedIOException", "timeout") shouldBe true
        SearchRescuePolicy.maxRescueAttempts("java.io.InterruptedIOException", "timeout") shouldBe 1
        // A class that names the timeout rescues even without a message
        SearchRescuePolicy.isRescuable("java.util.concurrent.TimeoutException", null) shouldBe true
        SearchRescuePolicy.isRescuable("java.net.SocketTimeoutException", "Read timed out") shouldBe true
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
