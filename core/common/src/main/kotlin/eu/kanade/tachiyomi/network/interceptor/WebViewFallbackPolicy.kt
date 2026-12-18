package eu.kanade.tachiyomi.network.interceptor

import java.io.IOException
import java.net.UnknownHostException

/**
 * Pure (Android-free) decision layer of the WebView fetch fallback, extracted verbatim from
 * WebViewFetchFallbackInterceptor so its trigger rules and guards are unit-testable on the
 * JVM (same pattern as FetchSession.kt). The big OkHttp engine stays untouched: this class
 * only decides WHEN a WebView attempt may happen and keeps the per-host cooldown bookkeeping.
 *
 * Behavior preserved at extraction time (the audited state, PROMPT 7 baseline):
 *  - fallback triggered by the deterministic HTTP-code whitelist (P1-5/T-10.10:
 *    {401,403,404,405,406,409,410,425,429} + 5xx — 404/410 stay in per D-A: soft-404
 *    walls serve a page to browsers, so a WebView can clear them; 401 joined on
 *    2026-12-16 by the owner's decision, see FALLBACK_CODES) + method whitelist GET/POST
 *  - network exceptions never trigger the fallback (they propagate in the interceptor)
 *  - one WebView attempt per request (structural, in the interceptor), per-host lock,
 *    2-minute warm pool (interceptor-side), 10-minute per-host cooldown after a failure
 *
 * PROMPT 7 target behaviors (W1-W5) land as green commits behind the tests in
 * WebViewFallbackPolicyTest:
 *  W1 any HTTP error code triggers; W2 the exception branch triggers; W3 no-connectivity
 *  exemption; W4 configurable cooldown + no-amplification guards; W5 per-host usage report.
 */
class WebViewFallbackPolicy(
    private val clock: () -> Long = System::currentTimeMillis,
) {

    /** Per-host cooldown applied after a failed WebView attempt. */
    @Volatile
    var cooldownMs: Long = DEFAULT_COOLDOWN_MS

    private val cooldowns = LruHostRegistry<String, Long>(MAX_HOST_ENTRIES)

    // W5: per-host "fallback used / result" record feeding the problem-source reports.
    // Declared here from the start (API contract of the red commit); it records no-ops
    // until its green commit.
    private val tracker = FallbackUsageTracker(MAX_HOST_ENTRIES)

    /**
     * Whether a failed request (an HTTP error status code or a network exception) is allowed
     * to attempt the WebView fallback for [host] right now.
     *
     * P1-1 (T-10.6): [hasConnectivity] is LAZY — the probe only runs once method and the
     * failure criteria already pass, so a stream of healthy 200 responses never pays the
     * ConnectivityManager IPC.
     */
    fun shouldAttempt(
        host: String,
        method: String,
        statusCode: Int? = null,
        cause: Throwable? = null,
        challengePage: Boolean = false,
        hasConnectivity: () -> Boolean = { true },
    ): Boolean {
        if (method !in SUPPORTED_METHODS) return false
        // A name that does not resolve cannot be rescued by a browser: the WebView
        // resolves through the same system DNS. The probe found 6 dead domains
        // (2026-12-16); attempting them anyway only burns the attempt's time and holds
        // the per-host lock during mass searches.
        if (cause is UnknownHostException) return false
        // W2: a network failure (IOException and its subtypes) is as much a "first try
        // failed" as an HTTP error code — it gets the WebView second try too. Anything that
        // is not an HTTP error and not a network exception (2xx/3xx codes, non-I/O bugs)
        // never triggers — with ONE exception: an anti-bot challenge page served with a
        // success code ([challengePage]). The status says 200 but the body is a wall, and
        // the caller above (the extension) dies parsing HTML where it expected data —
        // the source probe's «false errors» (SapphireScan, Novato Scans, 2026-12-16).
        val failure = (statusCode != null && statusCode in FALLBACK_CODES) ||
            cause is IOException ||
            challengePage
        if (!failure) return false
        // W3 (technical exemption, user-vetoable until the merge gate): with no connectivity
        // at all (airplane mode / no network) a WebView cannot load anything either, so the
        // attempt is skipped to save battery. If the user vetoes W3 this check goes away and
        // every failure triggers again. Lazy (T-10.6): only evaluated on real failures.
        if (!hasConnectivity()) return false
        val lastFailure = cooldowns[host] ?: return true
        val allowed = clock() - lastFailure > cooldownMs
        // Registro del motor (2026-12-17): an attempt the cooldown turns away is
        // COUNTED, so the engine log can tell «the fallback failed» from «the
        // fallback was barely allowed to act». Counting only — the decision and
        // its timing are unchanged.
        if (!allowed) tracker.recordSuppressed(host)
        return allowed
    }

    /**
     * Records the outcome of a WebView attempt: failures start the per-host cooldown.
     */
    fun recordResult(
        host: String,
        success: Boolean,
        statusCode: Int? = null,
        cause: Throwable? = null,
    ) {
        if (!success) cooldowns[host] = clock()
        tracker.record(host, success, statusCode, cause, usedAt = clock())
    }

    /** W5: aggregated per-host view of "fallback used / result", newest state last. */
    fun usageReport(): List<HostFallbackSummary> = tracker.summary()

    /**
     * Registro del motor (2026-12-17): records one full attempt — trigger and
     * facts — in the per-host tracker. A failed attempt starts the per-host
     * cooldown, exactly as [recordResult] does; the interceptor now reports
     * through this richer door and [recordResult] stays for the simpler callers.
     */
    fun recordAttempt(host: String, attempt: RecordedFallbackAttempt) {
        if (!attempt.delivered) cooldowns[host] = clock()
        tracker.recordAttempt(host, attempt)
    }

    /** Registro del motor: counts an attempt the cooldown turned away (see [shouldAttempt]). */
    fun recordSuppressed(host: String) = tracker.recordSuppressed(host)

    /**
     * Whether the head of a response body is an anti-bot challenge page rather than
     * content. Two layers, both deliberately narrow — the secondary engine is a
     * scalpel: a miss costs nothing and a false hit costs one cooled-down attempt.
     *
     * Layer 1, signatures: the markers of the anti-bot systems sources actually run
     * (Cloudflare family, DDoS-Guard, Sucuri, Incapsula/Imperva) plus the stock
     * phrases of their interstitials («Just a moment», «Checking your browser»,
     * «Verifying you are human»). Ordinary HTML a scraper extension legitimately
     * parses matches none of them.
     *
     * Layer 2, the silhouette (2026-12-16, the owner's adaptive-engine call):
     * SapphireScan, Novato Scans and QToon kept receiving HTML walls from systems
     * the signature list does not know, so an unknown vendor is caught by SHAPE
     * instead of by name — a page whose head carries a script, at least one
     * verification/redirect hint, and almost no visible text is a wall whatever
     * served it; real content in its first 16 KB always carries more text than
     * [MAX_CHALLENGE_VISIBLE_TEXT] characters.
     */
    fun isChallengePage(bodyPrefix: String): Boolean =
        CHALLENGE_MARKERS.any { bodyPrefix.contains(it, ignoreCase = true) } || isChallengeShaped(bodyPrefix)

    /** Layer 2 of [isChallengePage]: the generic silhouette of a challenge interstitial. */
    private fun isChallengeShaped(bodyPrefix: String): Boolean {
        if (!bodyPrefix.contains("<script", ignoreCase = true)) return false
        if (CHALLENGE_HINTS.none { bodyPrefix.contains(it, ignoreCase = true) }) return false
        return visibleText(bodyPrefix).length < MAX_CHALLENGE_VISIBLE_TEXT
    }

    /** The body's human-visible text: script/style blocks and tags stripped, whitespace collapsed. */
    private fun visibleText(bodyPrefix: String): String =
        bodyPrefix
            .replace(SCRIPT_BLOCK, " ")
            .replace(STYLE_BLOCK, " ")
            .replace(TAG, " ")
            .replace(WHITESPACE_RUN, " ")
            .trim()

    companion object {
        // W1 was every 4xx/5xx; P1-5 (T-10.10) narrows it to DETERMINISTIC codes — ones a
        // WebView can actually fix (challenge/WAF walls, bot checks, throttling). A WebView
        // cannot repair 400 (bad request) or 416 (range). D-A (auditoría pre-merge PR #23):
        // 404/410 STAY in the set — soft-404 walls serve a PAGE to browsers, so the WebView
        // can clear them; the link repairer's 3-streak only owns genuinely gone links.
        // 401 JOINS the set by the owner's decision (2026-12-16), reversing the P1-5
        // exclusion on probe evidence: Gistamis House answers 401 ONLY on the search door
        // while its direct door works without any login — a door-specific 401 where the
        // browser context (cookies/session) can hold what the API door lacks. A genuinely
        // auth-walled endpoint pays one cooled-down attempt and nothing more.
        val FALLBACK_CODES: Set<Int> = setOf(401, 403, 404, 405, 406, 409, 410, 425, 429) + (500..599).toSet()
        val SUPPORTED_METHODS = setOf("GET", "POST")
        const val DEFAULT_COOLDOWN_MS = 10L * 60_000L

        /** Anti-bot challenge signatures for [isChallengePage] layer 1; see its KDoc. */
        private val CHALLENGE_MARKERS = listOf(
            "cdn-cgi/challenge-platform",
            "challenges.cloudflare.com",
            "cf-turnstile",
            "_cf_chl_opt",
            "ddos-guard",
            "sucuri",
            "incapsula",
            "imperva",
            "just a moment",
            "checking your browser",
            "verifying you are human",
        )

        /**
         * Layer-2 hints for [isChallengePage]: words a challenge interstitial carries
         * and a content page's head rarely does. Never sufficient on their own — the
         * silhouette also demands a script and almost no visible text.
         */
        private val CHALLENGE_HINTS = listOf(
            "challenge",
            "captcha",
            "verifying",
            "verificando",
            "comprobando",
            "please wait",
            "un momento",
            "refresh",
            "redirect",
        )

        /** A challenge interstitial shows a sentence or two; content shows far more. */
        private const val MAX_CHALLENGE_VISIBLE_TEXT = 200

        private val SCRIPT_BLOCK = Regex("(?is)<script.*?</script>")
        private val STYLE_BLOCK = Regex("(?is)<style.*?</style>")
        private val TAG = Regex("<[^>]*>")
        private val WHITESPACE_RUN = Regex("\\s+")

        /** P1-6 (T-10.11): every per-host map is LRU-bounded to this many entries. */
        const val MAX_HOST_ENTRIES = 128
    }
}

/** W5: one aggregated row per host for the problem-source reports. */
data class HostFallbackSummary(
    val host: String,
    val attempts: Int,
    val successes: Int,
    val failures: Int,
    val lastUsedAt: Long,
    val lastSuccess: Boolean?,
    val lastStatusCode: Int?,
    val lastErrorKind: String?,
    /** Registro del motor: attempts the cooldown turned away (they never ran). */
    val suppressedByCooldown: Int = 0,
    /** Registro del motor: the last attempt's full record, when one was recorded with facts. */
    val lastAttempt: RecordedFallbackAttempt? = null,
)

/** Registro del motor: what called the WebView fallback into action for one attempt. */
enum class FallbackTriggerKind {
    /** The primary engine received a deterministic HTTP error code. */
    HTTP_CODE,

    /** A success response whose body was an anti-bot challenge page. */
    CHALLENGE_PAGE,

    /** The primary engine threw an I/O exception. */
    NETWORK_EXCEPTION,
}

/**
 * Registro del motor: the recorded facts of one fallback attempt, as the
 * interceptor observed them. This is capture, not decision: classifying the
 * attempt from these facts is fork-core's job (ADR-001), in
 * `fork.core.network.WebViewFallbackReport`.
 */
data class RecordedFallbackAttempt(
    val triggerKind: FallbackTriggerKind,
    /** The HTTP code that triggered the attempt; only for [FallbackTriggerKind.HTTP_CODE]. */
    val triggerCode: Int? = null,
    /** The exception's simple class name; only for [FallbackTriggerKind.NETWORK_EXCEPTION]. */
    val triggerErrorKind: String? = null,
    /** A challenge was observed during the attempt (mitigation header or wall-shaped page). */
    val challengeSeen: Boolean = false,
    /** The clearance cookie changed during the attempt: the challenge yielded. */
    val clearanceEarned: Boolean = false,
    /** The browser's final answer was still a challenge page. */
    val stillChallenged: Boolean = false,
    /** The fallback delivered the response that replaced the original. */
    val delivered: Boolean = false,
    /** The delivered response's code, or the original failure's code when nothing was delivered. */
    val resultCode: Int? = null,
    /** The controlled failure text the fetch session recorded; null on a silent timeout. */
    val failureText: String? = null,
    /** The attempt reused a warm pooled WebView instead of loading the page cold. */
    val warmEngine: Boolean = false,
    val usedAtMs: Long = 0L,
)

/**
 * W5: in-memory per-host registry of fallback usages. Pure Kotlin, unit-testable; the
 * interceptor feeds it after every WebView attempt so the existing problem-source reports
 * can state whether the fallback was tried for a host and how it ended.
 */
class FallbackUsageTracker(private val maxEntries: Int = WebViewFallbackPolicy.MAX_HOST_ENTRIES) {
    private data class Entry(
        var attempts: Int = 0,
        var successes: Int = 0,
        var failures: Int = 0,
        var lastUsedAt: Long = 0L,
        var lastSuccess: Boolean? = null,
        var lastStatusCode: Int? = null,
        var lastErrorKind: String? = null,
        var suppressedByCooldown: Int = 0,
        var lastAttempt: RecordedFallbackAttempt? = null,
    )

    // P1-6 (T-10.11): bounded — a browsing session can touch hundreds of hosts
    private val entries = LruHostRegistry<String, Entry>(maxEntries)

    fun record(
        host: String,
        success: Boolean,
        statusCode: Int?,
        cause: Throwable?,
        usedAt: Long = System.currentTimeMillis(),
    ) {
        val entry = entries.getOrPut(host) { Entry() }
        synchronized(entry) {
            entry.attempts++
            if (success) entry.successes++ else entry.failures++
            entry.lastUsedAt = usedAt
            entry.lastSuccess = success
            entry.lastStatusCode = statusCode
            entry.lastErrorKind = cause?.let { it::class.java.simpleName }
        }
    }

    /** Registro del motor: records one attempt with its full facts, totals included. */
    fun recordAttempt(host: String, attempt: RecordedFallbackAttempt) {
        val entry = entries.getOrPut(host) { Entry() }
        synchronized(entry) {
            entry.attempts++
            if (attempt.delivered) entry.successes++ else entry.failures++
            entry.lastUsedAt = attempt.usedAtMs
            entry.lastSuccess = attempt.delivered
            entry.lastStatusCode = attempt.resultCode
            entry.lastErrorKind = attempt.triggerErrorKind
            entry.lastAttempt = attempt
        }
    }

    /** Registro del motor: counts an attempt the cooldown turned away; it never ran. */
    fun recordSuppressed(host: String) {
        val entry = entries.getOrPut(host) { Entry() }
        synchronized(entry) {
            entry.suppressedByCooldown++
        }
    }

    fun summary(): List<HostFallbackSummary> = entries.entriesSnapshot().map { (host, entry) ->
        synchronized(entry) {
            HostFallbackSummary(
                host = host,
                attempts = entry.attempts,
                successes = entry.successes,
                failures = entry.failures,
                lastUsedAt = entry.lastUsedAt,
                lastSuccess = entry.lastSuccess,
                lastStatusCode = entry.lastStatusCode,
                lastErrorKind = entry.lastErrorKind,
                suppressedByCooldown = entry.suppressedByCooldown,
                lastAttempt = entry.lastAttempt,
            )
        }
    }.sortedBy { it.host }
}

/**
 * P1-6 (T-10.11): a thread-safe LRU map for per-host bookkeeping. Access-ordered
 * LinkedHashMap under one lock; the least recently used host is evicted once
 * [maxEntries] is exceeded. Replaces the unbounded ConcurrentHashMaps that used to
 * grow for the whole process lifetime.
 */
class LruHostRegistry<K : Any, V : Any>(private val maxEntries: Int) {

    init {
        require(maxEntries > 0) { "maxEntries must be positive" }
    }

    private val map = object : LinkedHashMap<K, V>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>): Boolean = size > maxEntries
    }

    @Synchronized
    operator fun get(key: K): V? = map[key]

    @Synchronized
    operator fun set(key: K, value: V) {
        map[key] = value
    }

    @Synchronized
    fun getOrPut(key: K, compute: () -> V): V = map.getOrPut(key, compute)

    @Synchronized
    fun remove(key: K): V? = map.remove(key)

    @Synchronized
    fun size(): Int = map.size

    @Synchronized
    fun entriesSnapshot(): List<Pair<K, V>> = map.entries.map { it.key to it.value }
}
