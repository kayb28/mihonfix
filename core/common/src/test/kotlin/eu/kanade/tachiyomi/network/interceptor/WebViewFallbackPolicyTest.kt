package eu.kanade.tachiyomi.network.interceptor

import fork.core.network.FallbackHostMemory
import fork.core.network.FallbackHostVerdict
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.junit.jupiter.api.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Behavior tests for the WebView fallback decision layer (PROMPT 7, behaviors W1-W5).
 * Red state: they run against the audited baseline (whitelist {403, 503}, exceptions never
 * trigger, connectivity ignored, cooldown fixed at 10 minutes, no usage report) and fail on
 * BEHAVIOR, one test group per behavior ID.
 *
 * These are pure JVM tests: WebView/OkHttp stay out of the picture, only the policy's
 * decisions are exercised (the interceptor wiring is device-validated per the merge gate).
 */
class WebViewFallbackPolicyTest {

    private class ControlledClock {
        var now = 1_000_000L
        fun tick(ms: Long) {
            now += ms
        }
    }

    private fun policy(clock: ControlledClock) = WebViewFallbackPolicy(clock = { clock.now })

    // region W1 — any HTTP error code triggers the WebView attempt
    // (T-10.10 / P1-5: narrowed to DETERMINISTIC codes. D-A ratifies the narrowing but
    // keeps 404/410 in the set: soft-404 walls serve a PAGE to browsers, so a WebView CAN
    // clear them; the link repairer's 3-streak only owns genuinely gone links)

    @Test
    fun `W1 deterministic 4xx codes still trigger the fallback`() {
        val c = ControlledClock()
        val p = policy(c)
        for (code in listOf(403, 405, 406, 409, 425, 429)) {
            p.shouldAttempt("host.example", "GET", statusCode = code) shouldBe true
        }
    }

    @Test
    fun `D-A soft-404 walls (404 and 410) trigger the fallback`() {
        val c = ControlledClock()
        val p = policy(c)
        for (code in listOf(404, 410)) {
            p.shouldAttempt("host.example", "GET", statusCode = code) shouldBe true
        }
    }

    @Test
    fun `T-10-10 non-deterministic 4xx codes do NOT trigger the fallback`() {
        val c = ControlledClock()
        val p = policy(c)
        for (code in listOf(400, 416, 418)) {
            p.shouldAttempt("host.example", "GET", statusCode = code) shouldBe false
        }
    }

    @Test
    fun `401 triggers the fallback since the owner's 2026-12-16 decision (Gistamis House)`() {
        val c = ControlledClock()
        val p = policy(c)
        p.shouldAttempt("host.example", "GET", statusCode = 401) shouldBe true
    }

    @Test
    fun `W1 any 5xx code triggers the fallback`() {
        // Since 2026-12-31 the non-origin 5xx are DOUBTFUL: they trigger on a
        // host without verdicts (this policy is fresh); the origin-down
        // family has its own test below and never triggers.
        val c = ControlledClock()
        val p = policy(c)
        for (code in listOf(500, 502, 503, 504)) {
            p.shouldAttempt("host.example", "GET", statusCode = code) shouldBe true
        }
    }

    @Test
    fun `disparo 2026-12-31 origin-down 5xx never trigger the fallback`() {
        // Cloudflare 520-524: the origin is dead or unreachable and a browser
        // receives the same code (the probe's Colorcito/Noblesse ~103-117 s).
        val c = ControlledClock()
        val p = policy(c)
        for (code in listOf(520, 521, 522, 523, 524)) {
            p.shouldAttempt("host.example", "GET", statusCode = code) shouldBe false
        }
    }

    @Test
    fun `W1 success and redirect codes do not trigger`() {
        val c = ControlledClock()
        val p = policy(c)
        for (code in listOf(200, 204, 301, 304)) {
            p.shouldAttempt("host.example", "GET", statusCode = code) shouldBe false
        }
    }

    @Test
    fun `W1 codes that already triggered keep triggering`() {
        val c = ControlledClock()
        val p = policy(c)
        for (code in listOf(403, 503)) {
            p.shouldAttempt("host.example", "GET", statusCode = code) shouldBe true
        }
    }

    // endregion

    // region Challenge pages served with a success code (probe «false errors», 2026-12-16)

    @Test
    fun `a challenge page on a 200 triggers the fallback, a plain 200 does not`() {
        val c = ControlledClock()
        val p = policy(c)
        p.shouldAttempt("host.example", "GET", statusCode = 200, challengePage = true) shouldBe true
        p.shouldAttempt("host.example", "GET", statusCode = 200, challengePage = false) shouldBe false
        p.shouldAttempt("host.example", "GET", statusCode = 200) shouldBe false
    }

    @Test
    fun `challenge detection matches cloudflare signatures and ignores ordinary html`() {
        val p = policy(ControlledClock())
        p.isChallengePage("<script src=\"/cdn-cgi/challenge-platform/h/b/orchestrate.js\">") shouldBe true
        p.isChallengePage("<div class=\"cf-turnstile\" data-sitekey=\"x\"></div>") shouldBe true
        p.isChallengePage("<script>window._cf_chl_opt = { cType: 'managed' };</script>") shouldBe true
        p.isChallengePage("<html><head><title>One Piece — Chapter 1</title></head>") shouldBe false
        p.isChallengePage("{\"data\": [{\"id\": 1, \"title\": \"One Piece\"}]}") shouldBe false
        p.isChallengePage("") shouldBe false
    }

    @Test
    fun `challenge detection catches the other anti-bot systems by signature`() {
        val p = policy(ControlledClock())
        p.isChallengePage("<script src=\"https://check.ddos-guard.net/check.js\"></script>") shouldBe true
        p.isChallengePage("<script src=\"/cdn-cgi/apps/head/sucuri-cloud.js\"></script>") shouldBe true
        p.isChallengePage("<script src=\"/_Incapsula_Resource?SWJIYLWA=abc\"></script>") shouldBe true
        p.isChallengePage("<html><head><title>Just a moment...</title></head>") shouldBe true
        p.isChallengePage("<html><title>Checking your browser before accessing the site</title>") shouldBe true
    }

    @Test
    fun `challenge detection catches an unknown vendor by silhouette`() {
        val p = policy(ControlledClock())
        // An interstitial from a system the signature list does not know: a script,
        // a verification hint and one sentence of visible text.
        p.isChallengePage(
            "<html><head><title>Un momento</title><script src=\"/verify/check.js\"></script></head>" +
                "<body><p>Verificando tu navegador antes de continuar</p></body></html>",
        ) shouldBe true
        p.isChallengePage(
            "<html><head><script>location.reload()</script></head>" +
                "<body><p>Please wait while we verify your request</p></body></html>",
        ) shouldBe true
    }

    @Test
    fun `challenge detection leaves real content pages alone`() {
        val p = policy(ControlledClock())
        // A chapter list: scripts in the head, but hundreds of characters of real text.
        p.isChallengePage(
            "<html><head><title>One Piece — Manga</title><script src=\"/assets/app.js\"></script></head>" +
                "<body><nav>Inicio Biblioteca Buscar</nav><h1>One Piece</h1>" +
                "<ul><li>Capítulo 1100 — El amanecer</li><li>Capítulo 1099 — La voluntad heredada</li>" +
                "<li>Capítulo 1098 — El nacimiento de Bonney</li><li>Capítulo 1097 — Ginny</li></ul>" +
                "<p>Sinopsis: Monkey D. Luffy quiere convertirse en el Rey de los Piratas.</p></body></html>",
        ) shouldBe false
        // An app shell (script bundle, almost no text) carries no verification hint:
        // the silhouette must not fire on it.
        p.isChallengePage(
            "<html><head><title>LectorWeb</title>" +
                "<script type=\"module\" src=\"/assets/index-a1b2.js\"></script></head>" +
                "<body><div id=\"root\"></div></body></html>",
        ) shouldBe false
        // A long article that merely TALKS about captchas: hint word and script
        // present, but far more visible text than any interstitial carries.
        p.isChallengePage(
            "<html><head><script src=\"/assets/analytics.js\"></script></head><body>" +
                "<h1>Cómo funciona un captcha</h1><p>Un captcha es una prueba diseñada para " +
                "distinguir a los humanos de los programas automáticos. Este artículo explica " +
                "su historia, sus variantes modernas y por qué algunos sitios lo muestran " +
                "antes de dejarte leer el contenido que viniste a buscar hoy.</p></body></html>",
        ) shouldBe false
    }

    // endregion

    // region W2 — the exception branch triggers; failures propagate

    @Test
    fun `W2 a network exception triggers the fallback`() {
        val c = ControlledClock()
        val p = policy(c)
        p.shouldAttempt("host.example", "GET", cause = IOException("connection reset")) shouldBe true
    }

    @Test
    fun `W2 a name that does not resolve never triggers the fallback`() {
        val c = ControlledClock()
        val p = policy(c)
        p.shouldAttempt(
            "host.example",
            "GET",
            cause = UnknownHostException("Unable to resolve host \"dead.example\""),
        ) shouldBe false
    }

    @Test
    fun `W2 a socket timeout triggers the fallback`() {
        // REVERSED by the owner's 2026-12-31 decision: a timeout is the site
        // being slow, not a wall — the WebView waits its own 20 s and fails
        // the same way (the probe's Ikigai false error). It fails fast now;
        // the calm pass's plain retry is its rescue lane.
        val c = ControlledClock()
        val p = policy(c)
        p.shouldAttempt("host.example", "GET", cause = SocketTimeoutException("read timed out")) shouldBe false
    }

    @Test
    fun `disparo 2026-12-31 a TLS failure never triggers the fallback`() {
        // The probe's Gremory/Kazoku Den: ~76 s of certificate errors a
        // browser cannot repair either.
        val c = ControlledClock()
        val p = policy(c)
        p.shouldAttempt(
            "host.example",
            "GET",
            cause = javax.net.ssl.SSLHandshakeException("certificate unknown"),
        ) shouldBe false
    }

    @Test
    fun `W2 non-network exceptions do not trigger the fallback`() {
        val c = ControlledClock()
        val p = policy(c)
        p.shouldAttempt("host.example", "GET", cause = IllegalStateException("bug")) shouldBe false
    }

    // endregion

    // region W3 — smart skip: with no connectivity the WebView attempt never happens

    @Test
    fun `W3 an HTTP error without connectivity does not trigger`() {
        val c = ControlledClock()
        val p = policy(c)
        p.shouldAttempt("host.example", "GET", statusCode = 403, hasConnectivity = { false }) shouldBe false
    }

    @Test
    fun `W3 a network exception without connectivity does not trigger`() {
        val c = ControlledClock()
        val p = policy(c)
        p.shouldAttempt(
            "host.example",
            "GET",
            cause = IOException("airplane mode"),
            hasConnectivity = { false },
        ) shouldBe false
    }

    @Test
    fun `W3 with connectivity the attempt is still allowed`() {
        val c = ControlledClock()
        val p = policy(c)
        p.shouldAttempt("host.example", "GET", statusCode = 403, hasConnectivity = { true }) shouldBe true
    }

    // endregion

    // region T-10.6 (P1-1) — the connectivity probe is LAZY: no IPC on the happy path

    @Test
    fun `T-10-6 a success or redirect response never queries connectivity`() {
        val c = ControlledClock()
        val p = policy(c)
        var probes = 0
        val countingProbe = {
            probes++
            true
        }
        for (code in listOf(200, 204, 301, 304)) {
            p.shouldAttempt("host.example", "GET", statusCode = code, hasConnectivity = countingProbe) shouldBe false
        }
        for (method in listOf("DELETE", "HEAD", "PUT")) {
            p.shouldAttempt("host.example", method, statusCode = 403, hasConnectivity = countingProbe) shouldBe false
        }
        p.shouldAttempt(
            "host.example",
            "GET",
            cause = IllegalStateException("bug"),
            hasConnectivity = countingProbe,
        ) shouldBe false
        probes shouldBe 0 // regression: the probe used to run on EVERY response
    }

    @Test
    fun `T-10-6 a real failure still consults connectivity`() {
        val c = ControlledClock()
        val p = policy(c)
        var probes = 0
        val countingProbe = {
            probes++
            true
        }
        p.shouldAttempt("host.example", "GET", statusCode = 403, hasConnectivity = countingProbe) shouldBe true
        probes shouldBe 1
    }

    // endregion

    // region W4 — guards intact and configurable: 1 attempt per request (structural),
    // per-host cooldown active, no WebView parade on a dead host

    @Test
    fun `W4 cooldown is active by default and conservative`() {
        val p = WebViewFallbackPolicy()
        p.cooldownMs shouldBe WebViewFallbackPolicy.DEFAULT_COOLDOWN_MS
        WebViewFallbackPolicy.DEFAULT_COOLDOWN_MS shouldBe 10L * 60_000L
    }

    @Test
    fun `W4 N failing requests to a dead host do not parade WebViews`() {
        val c = ControlledClock()
        val p = policy(c)
        var attempts = 0
        // N requests fail with a non-whitelisted code (the W1 case); each one may attempt the
        // WebView once, but after a failed attempt the host must be on cooldown
        repeat(5) {
            if (p.shouldAttempt("dead.example", "GET", statusCode = 500)) {
                attempts++
                p.recordResult("dead.example", success = false, statusCode = 500)
            }
        }
        attempts shouldBe 1
        // still on cooldown right after the failure
        p.shouldAttempt("dead.example", "GET", statusCode = 500) shouldBe false
        // and after the cooldown elapses, exactly one more attempt is allowed
        c.tick(p.cooldownMs + 1)
        p.shouldAttempt("dead.example", "GET", statusCode = 500) shouldBe true
    }

    @Test
    fun `W4 the cooldown is configurable`() {
        val c = ControlledClock()
        val p = policy(c)
        p.cooldownMs = 500L
        p.recordResult("dead.example", success = false, statusCode = 500)
        p.shouldAttempt("dead.example", "GET", statusCode = 500) shouldBe false
        c.tick(501L)
        p.shouldAttempt("dead.example", "GET", statusCode = 500) shouldBe true
    }

    @Test
    fun `W4 a successful attempt does not start the cooldown`() {
        val c = ControlledClock()
        val p = policy(c)
        p.recordResult("ok.example", success = true, statusCode = 200)
        p.shouldAttempt("ok.example", "GET", statusCode = 503) shouldBe true
    }

    @Test
    fun `W4 unsupported methods never trigger`() {
        val c = ControlledClock()
        val p = policy(c)
        p.shouldAttempt("host.example", "DELETE", statusCode = 404) shouldBe false
        p.shouldAttempt("host.example", "HEAD", statusCode = 404) shouldBe false
        p.shouldAttempt("host.example", "PUT", statusCode = 404) shouldBe false
    }

    @Test
    fun `W4 distinct hosts do not share the cooldown`() {
        val c = ControlledClock()
        val p = policy(c)
        p.recordResult("dead.example", success = false, statusCode = 500)
        p.shouldAttempt("other.example", "GET", statusCode = 500) shouldBe true
    }

    // endregion

    // region W5 — per-host "fallback used / result" report for the problem-source reports

    @Test
    fun `W5 the aggregator summarizes attempts per host`() {
        val p = WebViewFallbackPolicy()
        p.recordResult("a.example", success = true, statusCode = 403)
        p.recordResult("a.example", success = true, statusCode = 403)
        p.recordResult("a.example", success = false, statusCode = 500, cause = IOException("reset"))
        p.recordResult("b.example", success = false, statusCode = null, cause = SocketTimeoutException("t/o"))

        val report = p.usageReport()
        report.shouldHaveSize(2)

        val a = report.first { it.host == "a.example" }
        a.attempts shouldBe 3
        a.successes shouldBe 2
        a.failures shouldBe 1
        a.lastSuccess shouldBe false
        a.lastStatusCode shouldBe 500
        a.lastErrorKind.shouldBeInstanceOf<String>()

        val b = report.first { it.host == "b.example" }
        b.attempts shouldBe 1
        b.successes shouldBe 0
        b.failures shouldBe 1
        b.lastSuccess shouldBe false
        b.lastStatusCode shouldBe null
    }

    @Test
    fun `W5 a host without attempts does not appear in the report`() {
        val p = WebViewFallbackPolicy()
        p.shouldAttempt("never-tried.example", "GET", statusCode = 403)
        p.usageReport().shouldHaveSize(0)
    }

    // endregion

    // region T-10.11 (P1-6) — per-host maps are LRU-bounded, they never grow without limit

    @Test
    fun `T-10-11 the tracker never exceeds the host cap`() {
        val p = WebViewFallbackPolicy()
        repeat(200) { i -> p.recordResult("host-$i.example", success = true, statusCode = 403) }
        (p.usageReport().size <= WebViewFallbackPolicy.MAX_HOST_ENTRIES) shouldBe true
    }

    @Test
    fun `T-10-11 the tracker evicts the LEAST recently used hosts`() {
        val p = WebViewFallbackPolicy()
        repeat(WebViewFallbackPolicy.MAX_HOST_ENTRIES) { i ->
            p.recordResult("host-$i.example", success = true, statusCode = 403)
        }
        // the oldest host is still there; one more host evicts it
        p.usageReport().first { it.host == "host-0.example" }
        p.recordResult("host-new.example", success = true, statusCode = 403)
        p.usageReport().none { it.host == "host-0.example" } shouldBe true
        p.usageReport().any { it.host == "host-new.example" } shouldBe true
    }

    @Test
    fun `T-10-11 the cooldown map is bounded too`() {
        val c = ControlledClock()
        val p = policy(c)
        repeat(200) { i -> p.recordResult("host-$i.example", success = false, statusCode = 500) }
        p.usageReport().size shouldBe WebViewFallbackPolicy.MAX_HOST_ENTRIES
    }

    // endregion

    // region Registro del motor (2026-12-17) — full attempt records and suppressed counts

    @Test
    fun `registro a full attempt lands in the summary with its facts and totals`() {
        val c = ControlledClock()
        val p = policy(c)
        p.recordAttempt(
            "a.example",
            RecordedFallbackAttempt(
                triggerKind = FallbackTriggerKind.HTTP_CODE,
                triggerCode = 403,
                challengeSeen = true,
                delivered = false,
                resultCode = 403,
                failureText = "load error: net::ERR_FAILED",
                usedAtMs = c.now,
            ),
        )
        p.recordAttempt(
            "a.example",
            RecordedFallbackAttempt(
                triggerKind = FallbackTriggerKind.CHALLENGE_PAGE,
                challengeSeen = true,
                clearanceEarned = true,
                delivered = true,
                resultCode = 200,
                warmEngine = true,
                usedAtMs = c.now,
            ),
        )
        val a = p.usageReport().first { it.host == "a.example" }
        a.attempts shouldBe 2
        a.successes shouldBe 1
        a.failures shouldBe 1
        a.lastStatusCode shouldBe 200
        val last = a.lastAttempt!!
        last.triggerKind shouldBe FallbackTriggerKind.CHALLENGE_PAGE
        last.clearanceEarned shouldBe true
        last.warmEngine shouldBe true
        last.delivered shouldBe true
    }

    @Test
    fun `registro a failed full attempt starts the cooldown, a delivered one does not`() {
        val c = ControlledClock()
        val p = policy(c)
        p.recordAttempt(
            "dead.example",
            RecordedFallbackAttempt(
                triggerKind = FallbackTriggerKind.HTTP_CODE,
                triggerCode = 500,
                delivered = false,
                resultCode = 500,
                usedAtMs = c.now,
            ),
        )
        p.shouldAttempt("dead.example", "GET", statusCode = 500) shouldBe false
        p.recordAttempt(
            "ok.example",
            RecordedFallbackAttempt(
                triggerKind = FallbackTriggerKind.HTTP_CODE,
                triggerCode = 403,
                delivered = true,
                resultCode = 200,
                usedAtMs = c.now,
            ),
        )
        p.shouldAttempt("ok.example", "GET", statusCode = 503) shouldBe true
    }

    @Test
    fun `registro attempts turned away by the cooldown are counted, not attempted`() {
        val c = ControlledClock()
        val p = policy(c)
        p.recordResult("dead.example", success = false, statusCode = 500)
        p.shouldAttempt("dead.example", "GET", statusCode = 500) shouldBe false
        p.shouldAttempt("dead.example", "GET", statusCode = 500) shouldBe false
        val dead = p.usageReport().first { it.host == "dead.example" }
        dead.attempts shouldBe 1
        dead.suppressedByCooldown shouldBe 2
        // After the cooldown elapses the door opens again and nothing more is counted.
        c.tick(p.cooldownMs + 1)
        p.shouldAttempt("dead.example", "GET", statusCode = 500) shouldBe true
        p.usageReport().first { it.host == "dead.example" }.suppressedByCooldown shouldBe 2
    }

    @Test
    fun `registro a host known only by suppressions appears with zero attempts`() {
        val p = WebViewFallbackPolicy()
        p.recordSuppressed("quiet.example")
        p.recordSuppressed("quiet.example")
        val quiet = p.usageReport().first { it.host == "quiet.example" }
        quiet.attempts shouldBe 0
        quiet.suppressedByCooldown shouldBe 2
        quiet.lastAttempt shouldBe null
    }

    // endregion

    // region Persistencia del registro (2026-12-18) — the record survives the process

    private class MemoryStore : FallbackUsageStore {
        var stored: StoredFallbackUsage? = null
        override fun load(): StoredFallbackUsage? = stored
        override fun save(data: StoredFallbackUsage) {
            stored = data
        }
    }

    @Test
    fun `persistencia el registro sobrevive a un reinicio de la policy`() {
        val store = MemoryStore()
        val c = ControlledClock()
        val first = WebViewFallbackPolicy(clock = { c.now }, store = store)
        first.recordAttempt(
            "a.example",
            RecordedFallbackAttempt(
                triggerKind = FallbackTriggerKind.HTTP_CODE,
                triggerCode = 401,
                delivered = true,
                resultCode = 200,
                usedAtMs = c.now,
            ),
        )
        // Past the save throttle, so the suppression below is written too.
        c.tick(1_500)
        first.recordSuppressed("b.example")

        val second = WebViewFallbackPolicy(clock = { c.now }, store = store)
        val a = second.usageReport().first { it.host == "a.example" }
        a.attempts shouldBe 1
        a.successes shouldBe 1
        a.lastAttempt?.triggerCode shouldBe 401
        second.usageReport().first { it.host == "b.example" }.suppressedByCooldown shouldBe 1
        second.usagePeriodStart() shouldBe 1_000_000L
    }

    @Test
    fun `persistencia el archivo guarda y lee el mismo registro`() {
        val dir = java.nio.file.Files.createTempDirectory("fallback-usage").toFile()
        val store = FileFallbackUsageStore(java.io.File(dir, "usage.bin"))
        val data = StoredFallbackUsage(
            periodStartMs = 123_456L,
            hosts = listOf(
                HostFallbackSummary(
                    host = "a.example",
                    attempts = 3,
                    successes = 2,
                    failures = 1,
                    lastUsedAt = 999L,
                    lastSuccess = false,
                    lastStatusCode = 403,
                    lastErrorKind = "IOException",
                    suppressedByCooldown = 2,
                    lastAttempt = RecordedFallbackAttempt(
                        triggerKind = FallbackTriggerKind.CHALLENGE_PAGE,
                        challengeSeen = true,
                        delivered = false,
                        resultCode = 403,
                        failureText = "load error: net::ERR_FAILED",
                        usedAtMs = 999L,
                    ),
                ),
            ),
        )
        store.save(data)
        store.load() shouldBe data
    }

    @Test
    fun `registro el desenlace de la búsqueda se suma al resumen del host`() {
        val c = ControlledClock()
        val policy = WebViewFallbackPolicy(clock = { c.now })
        policy.recordAttempt(
            "a.example",
            RecordedFallbackAttempt(
                triggerKind = FallbackTriggerKind.NETWORK_EXCEPTION,
                triggerErrorKind = "IOException",
                delivered = true,
                resultCode = 200,
                usedAtMs = c.now,
            ),
        )
        policy.recordSearchOutcome(
            "a.example",
            RecordedSearchOutcome(results = 0, atMs = c.now),
        )
        policy.recordSearchOutcome(
            "sin-motor.example",
            RecordedSearchOutcome(results = 5, atMs = c.now),
        )
        val report = policy.usageReport()
        report.first { it.host == "a.example" }.lastSearchOutcome?.results shouldBe 0
        // An outcome never creates a row on its own: the log joins the two
        // layers only where the engine acted.
        report.none { it.host == "sin-motor.example" } shouldBe true
    }

    @Test
    fun `persistencia el desenlace sobrevive a un reinicio de la policy`() {
        val store = MemoryStore()
        val c = ControlledClock()
        val first = WebViewFallbackPolicy(clock = { c.now }, store = store)
        first.recordAttempt(
            "a.example",
            RecordedFallbackAttempt(
                triggerKind = FallbackTriggerKind.HTTP_CODE,
                triggerCode = 522,
                delivered = true,
                resultCode = 200,
                usedAtMs = c.now,
            ),
        )
        c.tick(1_500)
        first.recordSearchOutcome(
            "a.example",
            RecordedSearchOutcome(errorKind = "ParseException", atMs = c.now),
        )
        val second = WebViewFallbackPolicy(clock = { c.now }, store = store)
        val outcome = second.usageReport().first { it.host == "a.example" }.lastSearchOutcome
        outcome?.errorKind shouldBe "ParseException"
        outcome?.results shouldBe null
    }

    @Test
    fun `persistencia un archivo v1 carga sin desenlaces`() {
        val dir = java.nio.file.Files.createTempDirectory("fallback-usage").toFile()
        val file = java.io.File(dir, "usage.bin")
        // The v1 layout, written by hand: no outcome block after the attempt.
        java.io.DataOutputStream(file.outputStream().buffered()).use { out ->
            out.writeInt(0x4D465542)
            out.writeInt(1)
            out.writeBoolean(true)
            out.writeLong(777L)
            out.writeInt(1)
            out.writeUTF("a.example")
            out.writeInt(2)
            out.writeInt(1)
            out.writeInt(1)
            out.writeLong(999L)
            out.writeBoolean(true)
            out.writeBoolean(false)
            out.writeBoolean(true)
            out.writeInt(403)
            out.writeBoolean(false)
            out.writeInt(0)
            out.writeBoolean(false)
        }
        val loaded = FileFallbackUsageStore(file).load()
        loaded?.periodStartMs shouldBe 777L
        loaded?.hosts?.size shouldBe 1
        loaded?.hosts?.first()?.lastSearchOutcome shouldBe null
    }

    @Test
    fun `persistencia un archivo corrupto se lee como registro vacío`() {
        val dir = java.nio.file.Files.createTempDirectory("fallback-usage").toFile()
        val file = java.io.File(dir, "usage.bin")
        file.writeBytes(byteArrayOf(1, 2, 3, 4, 5))
        FileFallbackUsageStore(file).load() shouldBe null
    }

    // endregion

    @Test
    fun `WEBVIEW-6 warm reuse trusts the current URL, not the requested origin`() {
        WebViewFallbackPolicy.originOf("https://a.example/path?q=1") shouldBe "https://a.example"
        WebViewFallbackPolicy.originOf("https://a.example:443/") shouldBe "https://a.example"
        WebViewFallbackPolicy.originOf("http://a.example:8080/") shouldBe "http://a.example:8080"
        WebViewFallbackPolicy.originOf("about:blank") shouldBe null
        WebViewFallbackPolicy.originOf(null) shouldBe null
        // Same origin, still on it: reusable.
        WebViewFallbackPolicy.isWarmReusable(
            "https://a.example",
            "https://a.example/other",
            "https://a.example",
        ) shouldBe true
        // Cross-origin redirect / SPA navigation away: not reusable.
        WebViewFallbackPolicy.isWarmReusable(
            "https://a.example",
            "https://b.example/",
            "https://a.example",
        ) shouldBe false
        // Error page / unknown current URL: not reusable.
        WebViewFallbackPolicy.isWarmReusable("https://a.example", "about:blank", "https://a.example") shouldBe false
        WebViewFallbackPolicy.isWarmReusable(null, "https://a.example/", "https://a.example") shouldBe false
    }

    @Test
    fun `WEBVIEW-7 POST replay only with idempotency key or form search`() {
        WebViewFallbackPolicy.postReplayAllowed(true, "application/json") shouldBe true
        WebViewFallbackPolicy.postReplayAllowed(false, "application/x-www-form-urlencoded") shouldBe true
        WebViewFallbackPolicy.postReplayAllowed(
            false,
            "application/x-www-form-urlencoded; charset=UTF-8",
        ) shouldBe true
        WebViewFallbackPolicy.postReplayAllowed(false, "application/json") shouldBe false
        WebViewFallbackPolicy.postReplayAllowed(false, null) shouldBe false
        WebViewFallbackPolicy.postReplayBlockReason(false, "application/json") shouldNotBe null
        WebViewFallbackPolicy.postReplayBlockReason(true, "application/json") shouldBe null
    }

    @Test
    fun `WEBVIEW-11 Retry-After parses seconds and HTTP-date, capped at 60 minutes`() {
        val now = 1_700_000_000_000L
        WebViewFallbackPolicy.parseRetryAfterMs("120", now) shouldBe 120_000L
        WebViewFallbackPolicy.parseRetryAfterMs("999999", now) shouldBe
            WebViewFallbackPolicy.MAX_RETRY_AFTER_MS
        WebViewFallbackPolicy.parseRetryAfterMs(null, now) shouldBe null
        WebViewFallbackPolicy.parseRetryAfterMs("garbage", now) shouldBe null
        // Tue, 14 Nov 2023 22:13:20 GMT == 1_700_000_000_000; +60s date:
        WebViewFallbackPolicy.parseRetryAfterMs("Tue, 14 Nov 2023 22:14:20 GMT", now) shouldBe 60_000L
        WebViewFallbackPolicy.parseRetryAfterMs("Tue, 14 Nov 2023 22:12:20 GMT", now) shouldBe 0L
    }

    @Test
    fun `WEBVIEW-11 Retry-After extends the cooldown as a floor`() {
        val c = ControlledClock()
        val p = policy(c)
        p.recordAttempt(
            "dead.example",
            RecordedFallbackAttempt(
                triggerKind = FallbackTriggerKind.HTTP_CODE,
                triggerCode = 429,
                delivered = false,
                resultCode = 429,
                retryAfterMs = 30L * 60_000L,
                usedAtMs = c.now,
            ),
        )
        c.tick(p.cooldownMs + 1)
        p.shouldAttempt("dead.example", "GET", statusCode = 429) shouldBe false
        c.tick(20L * 60_000L)
        p.shouldAttempt("dead.example", "GET", statusCode = 429) shouldBe true
    }

    // endregion

    // region Memoria por host (decisión del presidente, 2026-12-31): un fallo
    // dudoso se paga una vez por host y ventana de 7 días; el muro probado no
    // se desaprende; solo la puerta de registro completo alimenta la memoria.

    private class MemoryVerdictStore : FallbackVerdictStore {
        var stored: String? = null
        override fun load(): String? = stored
        override fun save(data: String) {
            stored = data
        }
    }

    private fun failedAttempt(code: Int, now: Long) = RecordedFallbackAttempt(
        triggerKind = FallbackTriggerKind.HTTP_CODE,
        triggerCode = code,
        delivered = false,
        resultCode = code,
        usedAtMs = now,
    )

    @Test
    fun `memoria un fallo dudoso pagado cierra el host por la ventana, no por el enfriamiento`() {
        val c = ControlledClock()
        val p = policy(c)
        p.recordAttempt("dead.example", failedAttempt(503, c.now))
        c.tick(p.cooldownMs + 1)
        p.shouldAttempt("dead.example", "GET", statusCode = 503) shouldBe false
        p.hostVerdict("dead.example") shouldBe FallbackHostVerdict.NO_RESCUE
        // The wall lane is another lane: a clear wall still attempts.
        p.shouldAttempt("dead.example", "GET", statusCode = 403) shouldBe true
        // A week later the host earns one new exploration.
        c.tick(FallbackHostMemory.VERDICT_WINDOW_MS)
        p.shouldAttempt("dead.example", "GET", statusCode = 503) shouldBe true
    }

    @Test
    fun `memoria un muro que falla no deja veredicto`() {
        val c = ControlledClock()
        val p = policy(c)
        p.recordAttempt("wall.example", failedAttempt(403, c.now))
        p.hostVerdict("wall.example") shouldBe null
        c.tick(p.cooldownMs + 1)
        p.shouldAttempt("wall.example", "GET", statusCode = 403) shouldBe true
    }

    @Test
    fun `memoria un exito marca el host como muro conocido y lo protege de un fallo dudoso`() {
        val c = ControlledClock()
        val p = policy(c)
        p.recordAttempt(
            "wall.example",
            RecordedFallbackAttempt(
                triggerKind = FallbackTriggerKind.HTTP_CODE,
                triggerCode = 403,
                delivered = true,
                resultCode = 200,
                usedAtMs = c.now,
            ),
        )
        p.hostVerdict("wall.example") shouldBe FallbackHostVerdict.WALL_KNOWN
        p.recordAttempt("wall.example", failedAttempt(503, c.now))
        p.hostVerdict("wall.example") shouldBe FallbackHostVerdict.WALL_KNOWN
        c.tick(p.cooldownMs + 1)
        p.shouldAttempt("wall.example", "GET", statusCode = 503) shouldBe true
    }

    @Test
    fun `memoria el veredicto sobrevive a un reinicio de la policy`() {
        val c = ControlledClock()
        val store = MemoryVerdictStore()
        val first = WebViewFallbackPolicy(clock = { c.now }, verdictStore = store)
        first.recordAttempt("dead.example", failedAttempt(503, c.now))
        val second = WebViewFallbackPolicy(clock = { c.now }, verdictStore = store)
        second.hostVerdict("dead.example") shouldBe FallbackHostVerdict.NO_RESCUE
        c.tick(first.cooldownMs + 1)
        second.shouldAttempt("dead.example", "GET", statusCode = 503) shouldBe false
    }

    // endregion
}
