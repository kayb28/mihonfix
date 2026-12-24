package eu.kanade.tachiyomi.network.interceptor

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.UnknownHostException
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

private const val MAX_ERROR_DETAIL_LENGTH = 120

/**
 * Walks [cause] to its root cause and returns (root simple class name, root message
 * truncated to [MAX_ERROR_DETAIL_LENGTH] characters, or null when missing or blank).
 * If [cause] has no nested cause, its own class name and message are returned.
 */
fun primaryErrorFacts(cause: Throwable): Pair<String, String?> {
    var current: Throwable = cause
    val seen = mutableSetOf<Throwable>()
    while (seen.add(current)) {
        val next = current.cause ?: break
        current = next
    }
    val kind = current::class.java.simpleName
    val detail = current.message
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?.take(MAX_ERROR_DETAIL_LENGTH)
    return kind to detail
}

/**
 * Parses an HTTP Retry-After header (delay-seconds or RFC 1123 HTTP-date) into a
 * non-negative delay in milliseconds relative to [nowMs], or null when absent/invalid.
 */
fun parseRetryAfterMs(header: String?, nowMs: Long): Long? {
    val trimmed = header?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    trimmed.toLongOrNull()?.let { seconds ->
        return if (seconds >= 0L) seconds * 1_000L else null
    }
    return try {
        val format = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("GMT")
            isLenient = false
        }
        val parsed = format.parse(trimmed) ?: return null
        (parsed.time - nowMs).coerceAtLeast(0L)
    } catch (_: ParseException) {
        null
    }
}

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
    store: FallbackUsageStore? = null,
) {

    /** Per-host cooldown applied after a failed WebView attempt. */
    @Volatile
    var cooldownMs: Long = DEFAULT_COOLDOWN_MS

    private val cooldowns = LruHostRegistry<String, Long>(MAX_HOST_ENTRIES)

    // In-memory Retry-After floor per host; expires strictly by time and is never persisted.
    private val retryAfterUntil = LruHostRegistry<String, Long>(MAX_HOST_ENTRIES)

    // W5: per-host "fallback used / result" record feeding the problem-source reports.
    // Declared here from the start (API contract of the red commit); it records no-ops
    // until its green commit. Registro del motor (2026-12-18): the record now
    // persists through the optional store — in memory it died with the process,
    // and the owner's normal gesture (run a search, close the app, share the
    // log later) erased it before it could be read.
    private val tracker = FallbackUsageTracker(MAX_HOST_ENTRIES, store, clock)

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
        retryAfterMs: Long? = null,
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
        val now = clock()
        if (retryAfterMs != null && retryAfterMs > 0L) {
            val newFloor = now + retryAfterMs
            val currentFloor = retryAfterUntil[host]
            retryAfterUntil[host] = if (currentFloor == null || newFloor > currentFloor) newFloor else currentFloor
        }
        val floor = retryAfterUntil[host]
        if (floor != null && now < floor) {
            tracker.recordSuppressed(host)
            return false
        }
        val lastFailure = cooldowns[host] ?: return true
        val allowed = now - lastFailure > cooldownMs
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

    /** Registro del motor: records the search layer's outcome for [host] (see [RecordedSearchOutcome]). */
    fun recordSearchOutcome(host: String, outcome: RecordedSearchOutcome) =
        tracker.recordSearchOutcome(host, outcome)

    /** Registro del motor: when the persisted record's period began; null while it is empty. */
    fun usagePeriodStart(): Long? = tracker.periodStartMs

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
    /** Registro del motor: the extension's last recorded search outcome for this host. */
    val lastSearchOutcome: RecordedSearchOutcome? = null,
)

/**
 * Registro del motor: the search layer's final word for one source — how many
 * titles its extension read from the response it was handed, or the error the
 * read ended with. Recorded by the app through NetworkHelper; the tracker
 * only keeps it, the joining with the engine's own record happens in the
 * report (fork-core).
 */
data class RecordedSearchOutcome(
    /** Titles the extension read; null when the search ended in an error instead. */
    val results: Int? = null,
    /** The error's simple class name; null when the search returned (even with zero). */
    val errorKind: String? = null,
    val atMs: Long = 0L,
    /** Formatted root error narrative ("<root>: <detail>" or "<root>"), null when absent. */
    val errorDetail: String? = null,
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
    /** The root cause's simple class name; only for [FallbackTriggerKind.NETWORK_EXCEPTION]. */
    val triggerRootErrorKind: String? = null,
    /** The root cause's message, truncated to 120 characters; null when missing or blank. */
    val triggerErrorDetail: String? = null,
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
 * W5: per-host registry of fallback usages. Pure Kotlin, unit-testable; the
 * interceptor feeds it after every WebView attempt so the existing problem-source reports
 * can state whether the fallback was tried for a host and how it ended.
 *
 * Registro del motor (2026-12-18): with a [FallbackUsageStore] attached, the
 * registry seeds itself from the stored record at birth and writes its state
 * back (throttled) as attempts land — the record survives the process, which
 * the owner's close-the-app-then-share workflow requires. Without a store it
 * behaves exactly as the original in-memory registry. Persistence is
 * best-effort by design: a store failure never reaches the fallback itself.
 */
class FallbackUsageTracker(
    private val maxEntries: Int = WebViewFallbackPolicy.MAX_HOST_ENTRIES,
    private val store: FallbackUsageStore? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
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

    // Registro del motor: the search layer's last outcome per host, in its own
    // bounded registry — a search touches far more hosts than the fallback
    // ever does, and those records must never evict a fallback entry. An
    // outcome only surfaces (summary, persistence) riding a host that has a
    // fallback entry: the log joins the two layers where the engine acted.
    private val outcomes = LruHostRegistry<String, RecordedSearchOutcome>(maxEntries * OUTCOME_BOUND_FACTOR)

    /** When the record's period began (its first recorded activity); null while empty. */
    @Volatile
    var periodStartMs: Long? = null
        private set

    private val persistLock = Any()
    private var dirty = false
    private var lastSaveMs = 0L

    init {
        store?.let { s ->
            runCatching { s.load() }.getOrNull()?.let { stored ->
                periodStartMs = stored.periodStartMs
                // Oldest first, so the LRU keeps the most recent hosts if the
                // stored record ever exceeds this tracker's bound.
                stored.hosts.sortedBy { it.lastUsedAt }.forEach { summary ->
                    entries[summary.host] = Entry(
                        attempts = summary.attempts,
                        successes = summary.successes,
                        failures = summary.failures,
                        lastUsedAt = summary.lastUsedAt,
                        lastSuccess = summary.lastSuccess,
                        lastStatusCode = summary.lastStatusCode,
                        lastErrorKind = summary.lastErrorKind,
                        suppressedByCooldown = summary.suppressedByCooldown,
                        lastAttempt = summary.lastAttempt,
                    )
                    summary.lastSearchOutcome?.let { outcomes[summary.host] = it }
                }
            }
        }
    }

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
        markActivity(usedAt)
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
        markActivity(attempt.usedAtMs)
    }

    /** Registro del motor: records the search layer's last outcome for [host]. */
    fun recordSearchOutcome(host: String, outcome: RecordedSearchOutcome) {
        outcomes[host] = outcome
        markActivity(outcome.atMs)
    }

    /** Registro del motor: counts an attempt the cooldown turned away; it never ran. */
    fun recordSuppressed(host: String) {
        val entry = entries.getOrPut(host) { Entry() }
        synchronized(entry) {
            entry.suppressedByCooldown++
        }
        markActivity(clock())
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
                lastSearchOutcome = outcomes[host],
            )
        }
    }.sortedBy { it.host }

    private fun markActivity(atMs: Long) {
        if (periodStartMs == null) periodStartMs = atMs
        val s = store ?: return
        synchronized(persistLock) {
            dirty = true
            val now = clock()
            if (now - lastSaveMs >= SAVE_INTERVAL_MS) {
                lastSaveMs = now
                dirty = false
                runCatching { s.save(StoredFallbackUsage(periodStartMs, summary())) }
            }
        }
    }

    private companion object {
        /** Writes are coalesced: at most one per second while activity flows. */
        const val SAVE_INTERVAL_MS = 1_000L

        /** The outcome registry's bound, as a multiple of the fallback entries bound. */
        const val OUTCOME_BOUND_FACTOR = 4
    }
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

/** The persisted shape of the fallback usage record: its period start and per-host rows. */
data class StoredFallbackUsage(
    val periodStartMs: Long?,
    val hosts: List<HostFallbackSummary>,
)

/**
 * Registro del motor: the persistence door of [FallbackUsageTracker]. Kept as
 * an interface so the tracker stays JVM-pure and testable; the production
 * implementation is [FileFallbackUsageStore]. Implementations may fail
 * quietly — the tracker treats every store error as «no persistence».
 */
interface FallbackUsageStore {
    fun load(): StoredFallbackUsage?
    fun save(data: StoredFallbackUsage)
}

/**
 * [FallbackUsageStore] over a small binary file (DataOutputStream format,
 * versioned). Binary rather than JSON: core/common carries no serializer for
 * this layer, the record is the app's own, and the format is exact — a
 * corrupt or foreign file reads back as «no record», never as wrong numbers.
 * Writes go to a sibling temp file and rename over the target, so a process
 * death mid-write leaves the previous record intact.
 */
class FileFallbackUsageStore(private val file: File) : FallbackUsageStore {

    override fun load(): StoredFallbackUsage? {
        if (!file.isFile) return null
        return try {
            file.inputStream().buffered().use { readFrom(it) }
        } catch (e: Exception) {
            null
        }
    }

    override fun save(data: StoredFallbackUsage) {
        try {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.outputStream().buffered().use { writeTo(data, it) }
            if (!tmp.renameTo(file)) {
                file.outputStream().buffered().use { writeTo(data, it) }
                tmp.delete()
            }
        } catch (e: Exception) {
            // Best-effort: persistence never breaks the fallback.
        }
    }

    private fun writeTo(data: StoredFallbackUsage, raw: OutputStream) {
        val out = DataOutputStream(raw)
        out.writeInt(MAGIC)
        out.writeInt(VERSION)
        out.writeNullableLong(data.periodStartMs)
        out.writeInt(data.hosts.size)
        for (host in data.hosts) {
            out.writeUTF(host.host)
            out.writeInt(host.attempts)
            out.writeInt(host.successes)
            out.writeInt(host.failures)
            out.writeLong(host.lastUsedAt)
            out.writeNullableBoolean(host.lastSuccess)
            out.writeNullableInt(host.lastStatusCode)
            out.writeNullableUtf(host.lastErrorKind)
            out.writeInt(host.suppressedByCooldown)
            out.writeBoolean(host.lastAttempt != null)
            host.lastAttempt?.let { writeAttempt(out, it) }
            out.writeBoolean(host.lastSearchOutcome != null)
            host.lastSearchOutcome?.let { outcome ->
                out.writeNullableInt(outcome.results)
                out.writeNullableUtf(outcome.errorKind)
                out.writeNullableUtf(outcome.errorDetail)
                out.writeLong(outcome.atMs)
            }
        }
        out.flush()
    }

    private fun writeAttempt(out: DataOutputStream, attempt: RecordedFallbackAttempt) {
        out.writeInt(attempt.triggerKind.ordinal)
        out.writeNullableInt(attempt.triggerCode)
        out.writeNullableUtf(attempt.triggerErrorKind)
        out.writeNullableUtf(attempt.triggerRootErrorKind)
        out.writeNullableUtf(attempt.triggerErrorDetail)
        out.writeBoolean(attempt.challengeSeen)
        out.writeBoolean(attempt.clearanceEarned)
        out.writeBoolean(attempt.stillChallenged)
        out.writeBoolean(attempt.delivered)
        out.writeNullableInt(attempt.resultCode)
        out.writeNullableUtf(attempt.failureText)
        out.writeBoolean(attempt.warmEngine)
        out.writeLong(attempt.usedAtMs)
    }

    private fun readFrom(raw: InputStream): StoredFallbackUsage? {
        val input = DataInputStream(raw)
        if (input.readInt() != MAGIC) return null
        // v1 files predate the search-outcome block; v2 files predate root error
        // facts and outcome errorDetail. Anything newer is not guessed at.
        val version = input.readInt()
        if (version < 1 || version > VERSION) return null
        val periodStartMs = input.readNullableLong()
        val count = input.readInt()
        if (count < 0 || count > MAX_STORED_HOSTS) return null
        val hosts = List(count) {
            val host = input.readUTF()
            val attempts = input.readInt()
            val successes = input.readInt()
            val failures = input.readInt()
            val lastUsedAt = input.readLong()
            val lastSuccess = input.readNullableBoolean()
            val lastStatusCode = input.readNullableInt()
            val lastErrorKind = input.readNullableUtf()
            val suppressedByCooldown = input.readInt()
            val lastAttempt = if (input.readBoolean()) readAttempt(input, version) else null
            val lastSearchOutcome = if (version >= 2 && input.readBoolean()) {
                RecordedSearchOutcome(
                    results = input.readNullableInt(),
                    errorKind = input.readNullableUtf(),
                    errorDetail = if (version >= 3) input.readNullableUtf() else null,
                    atMs = input.readLong(),
                )
            } else {
                null
            }
            HostFallbackSummary(
                host = host,
                attempts = attempts,
                successes = successes,
                failures = failures,
                lastUsedAt = lastUsedAt,
                lastSuccess = lastSuccess,
                lastStatusCode = lastStatusCode,
                lastErrorKind = lastErrorKind,
                suppressedByCooldown = suppressedByCooldown,
                lastAttempt = lastAttempt,
                lastSearchOutcome = lastSearchOutcome,
            )
        }
        return StoredFallbackUsage(periodStartMs, hosts)
    }

    private fun readAttempt(input: DataInputStream, version: Int): RecordedFallbackAttempt {
        val kind = FallbackTriggerKind.entries.getOrElse(input.readInt()) { FallbackTriggerKind.NETWORK_EXCEPTION }
        val triggerCode = input.readNullableInt()
        val triggerErrorKind = input.readNullableUtf()
        val triggerRootErrorKind = if (version >= 3) input.readNullableUtf() else null
        val triggerErrorDetail = if (version >= 3) input.readNullableUtf() else null
        return RecordedFallbackAttempt(
            triggerKind = kind,
            triggerCode = triggerCode,
            triggerErrorKind = triggerErrorKind,
            triggerRootErrorKind = triggerRootErrorKind,
            triggerErrorDetail = triggerErrorDetail,
            challengeSeen = input.readBoolean(),
            clearanceEarned = input.readBoolean(),
            stillChallenged = input.readBoolean(),
            delivered = input.readBoolean(),
            resultCode = input.readNullableInt(),
            failureText = input.readNullableUtf(),
            warmEngine = input.readBoolean(),
            usedAtMs = input.readLong(),
        )
    }

    private fun DataOutputStream.writeNullableLong(value: Long?) {
        writeBoolean(value != null)
        if (value != null) writeLong(value)
    }

    private fun DataOutputStream.writeNullableInt(value: Int?) {
        writeBoolean(value != null)
        if (value != null) writeInt(value)
    }

    private fun DataOutputStream.writeNullableBoolean(value: Boolean?) {
        writeBoolean(value != null)
        if (value != null) writeBoolean(value)
    }

    private fun DataOutputStream.writeNullableUtf(value: String?) {
        writeBoolean(value != null)
        if (value != null) writeUTF(value)
    }

    private fun DataInputStream.readNullableLong(): Long? = if (readBoolean()) readLong() else null

    private fun DataInputStream.readNullableInt(): Int? = if (readBoolean()) readInt() else null

    private fun DataInputStream.readNullableBoolean(): Boolean? = if (readBoolean()) readBoolean() else null

    private fun DataInputStream.readNullableUtf(): String? = if (readBoolean()) readUTF() else null

    private companion object {
        const val MAGIC = 0x4D465542 // "MFUB"
        const val VERSION = 3

        /** A stored record never holds more hosts than the tracker's own bound. */
        const val MAX_STORED_HOSTS = 1_024
    }
}
