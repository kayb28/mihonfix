package eu.kanade.tachiyomi.network.interceptor

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.webkit.JavaScriptExecutionWorld
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import eu.kanade.tachiyomi.network.AndroidCookieJar
import eu.kanade.tachiyomi.network.NetworkPreferences
import eu.kanade.tachiyomi.util.system.SENSITIVE_WEBVIEW_HEADERS
import eu.kanade.tachiyomi.util.system.WebViewUtil
import eu.kanade.tachiyomi.util.system.isOutdated
import eu.kanade.tachiyomi.util.system.setDefaultSettings
import eu.kanade.tachiyomi.util.system.setUserAgent
import eu.kanade.tachiyomi.util.system.toWebViewHeaders
import eu.kanade.tachiyomi.util.system.toast
import eu.kanade.tachiyomi.util.system.withoutSensitiveWebViewHeaders
import fork.core.network.BridgeMessagePolicy
import fork.core.network.DomainOverrideHelper
import fork.core.network.EngineAdmissionGate
import fork.core.network.EngineOwnership
import fork.core.network.FallbackCallGuard
import fork.core.network.FallbackDeliveryPolicy
import fork.core.network.FallbackRevalidationPolicy
import fork.core.network.SetupGate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import logcat.LogPriority
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import tachiyomi.core.common.util.system.logcat
import tachiyomi.i18n.MR
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.write

/**
 * A "second web engine" fallback: when a source keeps blocking Mihon's plain OkHttp requests
 * (HTTP 403/503, including Cloudflare challenges that were solved but whose clearance gets
 * rejected again because OkHttp's TLS fingerprint differs from a real browser), the failed
 * request is retried through the system WebView's Chromium network stack and the result is
 * served back to the caller as a normal OkHttp response.
 *
 * How it works:
 *  1. A headless WebView is created with the original request's User-Agent.
 *  2. The URL is loaded once, which lets any JS anti-bot challenge auto-solve in a real
 *     browser context (cf_clearance lands in the shared CookieManager).
 *  3. An injected `fetch()` re-issues the original request from inside the page, using the
 *     browser's own TLS fingerprint, headers and cookies. The response is streamed back in
 *     base64 chunks through a WebMessage bridge and reassembled into an OkHttp Response.
 *
 * Level 2: if a host needed this fallback more than once recently, the used WebView is kept
 * warm in a small pool (2 minutes idle TTL) so subsequent requests for that origin skip the
 * page load entirely.
 *
 * Global admission (M2): the per-host lock serializes attempts per host, but at most
 * [EngineAdmissionGate.MAX_ACTIVE_ENGINES] engines are active at once across ALL hosts —
 * a mass search against several blocked hosts no longer spawns one Chromium renderer per
 * host. Attempts that cannot get a slot within their call budget fail clean and the
 * caller surfaces its original response untouched.
 *
 * Failures are non-destructive: the original blocked response is returned untouched and the
 * host enters a 10 minute cooldown to avoid hammering sites that can't be helped this way.
 */
class WebViewFetchFallbackInterceptor(
    private val context: Context,
    private val cookieManager: AndroidCookieJar,
    private val appScope: CoroutineScope,
    private val userAgentProvider: () -> String,
    private val preferences: NetworkPreferences,
    // D3: the ONE domain-override helper instance, shared with the OkHttp path (PROMPT 8
    // audited fact: both paths share the network layer — one implementation, two callers).
    private val domainOverride: DomainOverrideHelper,
) : WebViewInterceptor(context, appScope, userAgentProvider) {

    private val mainHandler = Handler(Looper.getMainLooper())

    // Requests to a host share its lock while the fallback runs, so concurrent requests to the
    // same host wait for one WebView instead of each opening their own
    // E2 (auditoría pre-merge PR #23): NOT in the LRU — evicting a lock entry while a request
    // holds it would let a second request create a fresh lock and run a SECOND fallback for
    // the same downed host in parallel. An unbounded ReentrantReadWriteLock per touched host
    // is tiny (bounded in practice by unique hosts with in-flight fallbacks); the LRU cap
    // stays on activations/cooldowns/tracker, which hold no synchronization invariant.
    // WEBVIEW-11: reference-counted so entries are removed at zero instead of growing
    // by one per host ever attempted. The refcount is taken under [hostLocksMutex]
    // BEFORE waiting on the lock, so a held or queued lock is never evicted (the E2
    // invariant above): removal only happens when nobody holds or waits for it.
    private class HostLockEntry {
        val lock = ReentrantReadWriteLock()
        var refs = 0
    }

    private val hostLocks = ConcurrentHashMap<String, HostLockEntry>()
    private val hostLocksMutex = Any()

    private fun acquireHostLock(host: String): HostLockEntry = synchronized(hostLocksMutex) {
        hostLocks.getOrPut(host) { HostLockEntry() }.also { it.refs++ }
    }

    private fun releaseHostLock(host: String, entry: HostLockEntry) {
        synchronized(hostLocksMutex) {
            entry.refs--
            if (entry.refs <= 0) hostLocks.remove(host, entry)
        }
    }

    // Fallback activations per host, used to decide when to keep a warm WebView (level 2).
    // P1-6 (T-10.11): bounded like every per-host map.
    private val activations = LruHostRegistry<String, ArrayDeque<Long>>(WebViewFallbackPolicy.MAX_HOST_ENTRIES)

    // Warm WebView pool keyed by origin (level 2)
    private val pool = ConcurrentHashMap<String, Engine>()
    private val poolMutex = Any()

    private val firstSuccessShown = AtomicBoolean(false)

    // P2: at most one fallback attempt per call, both routes (anti-reentry).
    private val callGuard = FallbackCallGuard()

    // M2: global admission for active engines (see EngineAdmissionGate).
    // Taken in attemptFallback — inside the per-host lock, after the
    // revalidation — and released in that same finally, so an attempt that
    // never runs never holds a slot and every taken slot is returned.
    private val engineAdmission = EngineAdmissionGate()

    // Pure decision layer (W1-W5): trigger rules and per-host cooldown bookkeeping live in
    // WebViewFallbackPolicy so they are unit-testable on the JVM. The interceptor only wires it.
    // Registro del motor (2026-12-18): the usage record persists to a file in
    // the app's internal storage — in memory it died with the process, and the
    // owner's close-then-share workflow erased it before it could be read.
    private val policy = WebViewFallbackPolicy(
        store = FileFallbackUsageStore(File(context.filesDir, "webview_fallback_usage.bin")),
    )

    init {
        appScope.launch(Dispatchers.Main) {
            while (isActive) {
                delay(POOL_SWEEP_INTERVAL_MS)
                evictIdleEngines()
            }
        }
    }

    override fun shouldIntercept(response: Response): Boolean {
        if (!preferences.webviewFallbackEnabled.get()) return false
        syncCooldown()
        val request = response.request
        if (response.isSuccessful) {
            // A success code can still be a wall: anti-bot challenges are served as 200
            // and the extension then dies parsing HTML where it expected data (the source
            // probe's «false errors»). Peek at the body's head — bounded, the body is NOT
            // consumed — and let the policy decide on the challenge signatures. Ordinary
            // HTML and every non-HTML success pass through untouched.
            if (request.method !in WebViewFallbackPolicy.SUPPORTED_METHODS) return false
            val contentType = response.header("Content-Type").orEmpty()
            if (!contentType.contains("text/html", ignoreCase = true)) return false
            val prefix = runCatching { response.peekBody(CHALLENGE_PEEK_BYTES).string() }
                .getOrDefault("")
            if (!policy.isChallengePage(prefix)) return false
            return policy.shouldAttempt(
                host = request.url.host,
                method = request.method,
                statusCode = response.code,
                challengePage = true,
                hasConnectivity = ::hasConnectivity,
            )
        }
        return policy.shouldAttempt(
            host = request.url.host,
            method = request.method,
            statusCode = response.code,
            // P1-1 (T-10.6): lazy — the ConnectivityManager IPC only fires for real failures
            hasConnectivity = ::hasConnectivity,
        )
    }

    // W2: network exceptions from the first OkHttp try get the same WebView second chance as
    // HTTP error codes. The policy only triggers for real network I/O failures; if the
    // WebView attempt also fails, WebViewInterceptor rethrows the ORIGINAL exception.
    override fun shouldInterceptException(request: Request, cause: IOException): Boolean {
        if (!preferences.webviewFallbackEnabled.get()) return false
        syncCooldown()
        return policy.shouldAttempt(
            host = request.url.host,
            method = request.method,
            cause = cause,
            hasConnectivity = ::hasConnectivity,
        )
    }

    override fun alreadyAttempted(chain: Interceptor.Chain): Boolean =
        callGuard.hasAttempted(chain.call())

    override fun interceptException(chain: Interceptor.Chain, request: Request, cause: IOException): Response? {
        val headersJson = request.toFetchHeadersJson()
        val bodyJson = request.toFetchBodyJson() ?: return null
        return attemptFallback(
            chain.call(),
            request,
            headersJson,
            bodyJson,
            failureStatusCode = null,
            triggerKind = FallbackTriggerKind.NETWORK_EXCEPTION,
            triggerCode = null,
            triggerErrorKind = cause::class.java.simpleName,
            remainingBudgetMs = remainingBudgetMs(chain),
        )
    }

    /** Registro del motor: the per-host fallback record, for the engine log in the source probe. */
    fun fallbackUsageReport(): List<HostFallbackSummary> = policy.usageReport()

    /** Registro del motor: records the search layer's outcome for [host] (see [RecordedSearchOutcome]). */
    fun recordSearchOutcome(host: String, outcome: RecordedSearchOutcome) =
        policy.recordSearchOutcome(host, outcome)

    /** Registro del motor: when the persisted record's period began; null while it is empty. */
    fun fallbackUsagePeriodStart(): Long? = policy.usagePeriodStart()

    override fun intercept(chain: Interceptor.Chain, request: Request, response: Response): Response {
        val headersJson = request.toFetchHeadersJson()
        val bodyJson = request.toFetchBodyJson()

        if (bodyJson == null) return response

        // Registro del motor: a successful response only reaches this point when
        // shouldIntercept saw a challenge page in it; anything else arrived with
        // its error code.
        val triggerKind = if (response.isSuccessful) {
            FallbackTriggerKind.CHALLENGE_PAGE
        } else {
            FallbackTriggerKind.HTTP_CODE
        }
        val fallback = attemptFallback(
            chain.call(),
            request,
            headersJson,
            bodyJson,
            failureStatusCode = response.code,
            triggerKind = triggerKind,
            triggerCode = if (triggerKind == FallbackTriggerKind.HTTP_CODE) response.code else null,
            remainingBudgetMs = remainingBudgetMs(chain),
            retryAfterMs = WebViewFallbackPolicy.parseRetryAfterMs(
                response.header("Retry-After"),
                System.currentTimeMillis(),
            ),
        )

        return if (fallback != null) {
            response.close()
            fallback
        } else {
            response
        }
    }

    /**
     * One guarded WebView attempt: per-host lock, exactly one retry per request, failure
     * recorded on the policy (cooldown). Returns null when the fallback yields nothing —
     * callers then surface the original response/exception untouched.
     */
    private fun attemptFallback(
        call: Any,
        request: Request,
        headersJson: JSONObject,
        bodyJson: JSONObject,
        failureStatusCode: Int?,
        triggerKind: FallbackTriggerKind,
        triggerCode: Int?,
        triggerErrorKind: String? = null,
        remainingBudgetMs: Long? = null,
        retryAfterMs: Long? = null,
    ): Response? {
        // D3: the WebView fetch follows the same domain move as the OkHttp path — the
        // helper is the single implementation, so both callers rewrite identically.
        // P2: mark the call before anything runs — whichever route got here
        // first spends the call's one attempt; re-entries return null and the
        // caller surfaces its original response/exception untouched.
        if (!callGuard.tryMark(call)) return null
        val request = domainOverride.rewriteRequest(request)
        val host = request.url.host
        // WEBVIEW-7: never replay a non-idempotent POST (see policy). The block is
        // recorded with its reason; the caller surfaces its original response/exception.
        if (request.method == "POST") {
            val contentType = request.body?.contentType()?.toString()
                ?: request.header("Content-Type")
            val blockReason = WebViewFallbackPolicy.postReplayBlockReason(
                hasIdempotencyKey = request.header("Idempotency-Key") != null,
                contentType = contentType,
            )
            if (blockReason != null) {
                policy.recordAttempt(
                    host,
                    RecordedFallbackAttempt(
                        triggerKind = triggerKind,
                        triggerCode = triggerCode,
                        triggerErrorKind = triggerErrorKind,
                        delivered = false,
                        resultCode = failureStatusCode,
                        failureText = blockReason,
                        usedAtMs = System.currentTimeMillis(),
                        method = request.method,
                        failureKind = "declined",
                        declinedReason = blockReason,
                    ),
                    coolDown = false,
                )
                return null
            }
        }
        val lockEntry = acquireHostLock(host)
        val lock = lockEntry.lock
        var fallback: Response? = null

        // P1 (auditoría Situs, hallazgo 1): the queue wait is bounded by the call's
        // remaining budget — a burst against a downed host must not park dispatcher
        // threads past the call deadline. On expiry the caller surfaces its original
        // response/exception untouched; no new error is invented.
        val waitStartMs = System.currentTimeMillis()
        val acquired = if (remainingBudgetMs == null) {
            lock.writeLock().lock()
            true
        } else {
            runCatching {
                lock.writeLock().tryLock(remainingBudgetMs.coerceAtLeast(0), TimeUnit.MILLISECONDS)
            }.getOrDefault(false)
        }
        if (!acquired) {
            releaseHostLock(host, lockEntry)
            return null
        }
        var admitted = false
        try {
            // P1: revalidate inside the lock. The attempt decision was taken before
            // queueing; if a previous attempt failed during the wait, the host is
            // cooling down and this queued attempt must not pay a second full run.
            // A previous success does not block it (another URL). The preference is
            // re-read too, so turning the fallback off stops queued attempts.
            syncCooldown()
            val decision = FallbackRevalidationPolicy.decide(
                enabled = preferences.webviewFallbackEnabled.get(),
                coolingDown = policy.isCoolingDown(host),
                remainingBudgetMs = remainingBudgetMs?.minus(System.currentTimeMillis() - waitStartMs),
            )
            if (decision != FallbackRevalidationPolicy.Decision.EXECUTE) {
                if (decision == FallbackRevalidationPolicy.Decision.SKIP_COOLDOWN) {
                    policy.recordSuppressed(host)
                }
                return null
            }
            // M2: global engine admission. The wait is bounded by what is
            // left of the call's budget (or one op timeout when the call
            // carries no deadline) — never unbounded. On expiry the attempt
            // fails clean: no engine was claimed, so nothing can orphan,
            // and the caller surfaces its original response/exception
            // untouched, exactly like the lock-timeout path above.
            val admissionWaitMs = remainingBudgetMs
                ?.minus(System.currentTimeMillis() - waitStartMs)
                ?: TimeUnit.SECONDS.toMillis(OP_TIMEOUT_SECONDS)
            if (!engineAdmission.tryAcquire(admissionWaitMs.coerceAtLeast(0))) {
                logcat(LogPriority.INFO) {
                    "WebView fallback skipped for $host: no engine slot within the call budget"
                }
                return null
            }
            admitted = true
            val trace = FallbackAttemptTrace()
            val attemptStartMs = System.currentTimeMillis()
            fallback = runCatching { fetchViaWebView(request, headersJson, bodyJson, trace) }
                .onFailure {
                    logcat(LogPriority.WARN, it) { "WebView fallback failed for $host" }
                    if (trace.failureText == null) trace.failureText = "fetch error: ${it.message}"
                }
                .getOrNull()

            // P2: the substitute is judged by its code, not its existence. A
            // trigger code (403/429/5xx…) is the wall answering again: close
            // it, count the attempt as not delivered with its real resultCode,
            // cool the host down, and let the caller surface its original
            // response/exception untouched. 404/410 are delivered without
            // counting success, with cooldown; a non-trigger 4xx is delivered
            // neutrally; only 2xx/3xx counts success (pool/toast).
            val delivery = FallbackDeliveryPolicy.decide(
                fallback?.code,
                WebViewFallbackPolicy.FALLBACK_CODES,
            )
            val substituteCode = fallback?.code
            if (delivery == FallbackDeliveryPolicy.Decision.REJECT_COOL && fallback != null) {
                trace.failureText = "fallback returned HTTP ${fallback.code}"
                fallback.close()
                fallback = null
            }

            if (delivery == FallbackDeliveryPolicy.Decision.DELIVER_SUCCESS) {
                onFallbackSuccess()
            }
            // Registro del motor: the attempt's full record (trigger + facts) joins
            // the W5 totals in the same write; a failure starts the host's cooldown
            // inside the policy, as recordResult did before.
            policy.recordAttempt(
                host,
                RecordedFallbackAttempt(
                    triggerKind = triggerKind,
                    triggerCode = triggerCode,
                    triggerErrorKind = triggerErrorKind,
                    // A challenge-page trigger means the wall was already seen on
                    // the primary path, even if the WebView load shows no header.
                    challengeSeen = trace.challengeSeen || triggerKind == FallbackTriggerKind.CHALLENGE_PAGE,
                    clearanceEarned = trace.clearanceEarned,
                    stillChallenged = trace.stillChallenged,
                    delivered = delivery == FallbackDeliveryPolicy.Decision.DELIVER_SUCCESS,
                    resultCode = substituteCode ?: failureStatusCode,
                    failureText = trace.failureText,
                    warmEngine = trace.warmEngine,
                    usedAtMs = System.currentTimeMillis(),
                    durationMs = System.currentTimeMillis() - attemptStartMs,
                    queueWaitMs = attemptStartMs - waitStartMs,
                    bytesTransferred = trace.bytesTransferred,
                    method = request.method,
                    finalHost = trace.finalUrl?.let { WebViewFallbackPolicy.originOf(it) },
                    retryAfterMs = retryAfterMs,
                    failureKind = trace.failureText?.substringBefore(':')?.trim(),
                    setCookieDropped = trace.setCookieDropped,
                ),
                coolDown = delivery == FallbackDeliveryPolicy.Decision.REJECT_COOL ||
                    delivery == FallbackDeliveryPolicy.Decision.DELIVER_COOL,
            )
            // W5: per-host "fallback used / outcome" line for problem-source triage; the
            // aggregated view (usageReport) feeds the source reports.
            logcat(LogPriority.INFO) {
                val last = policy.usageReport().firstOrNull { it.host == host }
                "WebView fallback host=$host ok=${delivery == FallbackDeliveryPolicy.Decision.DELIVER_SUCCESS} " +
                    "attempts=${last?.attempts ?: 0} successes=${last?.successes ?: 0} failures=${last?.failures ?: 0}"
            }
        } finally {
            // M2: the slot is returned on EVERY exit (success, failure,
            // exception) — a leaked permit would shrink the global budget
            // for the rest of the process.
            if (admitted) engineAdmission.release()
            lock.writeLock().unlock()
            releaseHostLock(host, lockEntry)
        }

        return fallback
    }

    /**
     * P1: the call's remaining budget in ms, from its deadline (the 2-minute
     * callTimeout in NetworkHelper); null when the call carries no deadline, in
     * which case the per-host queue wait stays unbounded, as before.
     */
    private fun remainingBudgetMs(chain: Interceptor.Chain): Long? {
        val timeout = chain.call().timeout()
        if (!timeout.hasDeadline()) return null
        return (timeout.deadlineNanoTime() - System.nanoTime()) / 1_000_000
    }

    /**
     * W4: the per-host cooldown is user-configurable (minutes, conservative 10-minute
     * default). Preferences are cached, so reading this per decision is cheap.
     */
    private fun syncCooldown() {
        val minutes = preferences.webviewFallbackCooldownMinutes.get()
        if (minutes > 0) {
            policy.cooldownMs = minutes * 60_000L
        }
    }

    /**
     * W3: total-connectivity probe. Without ANY network (airplane mode / radio off) a
     * WebView load cannot succeed either, so the fallback is not even attempted. This is a
     * plain "is there a network" check — a captive portal or a down site still reads as
     * connected and keeps the fallback enabled.
     */
    private fun hasConnectivity(): Boolean {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val network = manager.activeNetwork ?: return false
        val caps = manager.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun onFallbackSuccess() {
        if (firstSuccessShown.compareAndSet(false, true)) {
            mainHandler.post {
                runCatching { context.toast(MR.strings.information_webview_fallback_active, Toast.LENGTH_SHORT) }
            }
        }
    }

    // region WebView fetch

    @SuppressLint("SetJavaScriptEnabled")
    private fun fetchViaWebView(
        request: Request,
        headersJson: JSONObject,
        bodyJson: JSONObject,
        trace: FallbackAttemptTrace,
    ): Response? {
        val host = request.url.host
        val origin = request.url.origin()
        val session = FetchSession(MAX_RESPONSE_BYTES)
        val prevClearance = clearance(request.url)
        // A WebView can only load a page with GET; for other methods the clearance covers the
        // whole site, so it's earned on the site's root page instead (same trick as
        // CloudflareInterceptor).
        val challengeUrl = if (request.method == "GET") {
            request.url.toString()
        } else {
            request.url.newBuilder().encodedPath("/").query(null).fragment(null).build().toString()
        }
        // API credentials do not go into the WebView header set: the loaded page
        // could read them back out of its own request.
        val loadHeaders = request.headers.toWebViewHeaders().withoutSensitiveWebViewHeaders()
        val userAgent = request.header("User-Agent") ?: userAgentProvider()

        var engine: Engine? = null

        // P4: one-shot gate between the main-thread setup and the latch
        // timeout below — exactly one of them wins.
        val setupGate = SetupGate()

        fun startFetch() {
            if (session.fetchStarted || session.failed != null) return
            val e = engine ?: return
            session.fetchStarted = true
            // T-10.8 (P1-3): the fetch is starting — the NAV-max-wait timer is moot; cancel
            // it so it never fires on a session that is already in flight or done.
            e.navTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            e.navTimeoutRunnable = null
            e.sessionRef.set(session)
            try {
                e.webview.evaluateJavascript(buildFetchScript(request, headersJson, bodyJson, session.key), null)
            } catch (t: Throwable) {
                session.fail("evaluate failed: ${t.message}")
            }
        }

        fun installClient(e: Engine) {
            var listenerInjected = false
            e.webview.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    // WEBVIEW-6: record where the page actually landed, not what was asked for.
                    e.loadedOrigin = WebViewFallbackPolicy.originOf(url)
                    if (!e.useIsolatedWorld && !listenerInjected && url == challengeUrl) {
                        listenerInjected = true
                        // Legacy route: only the mihonfix interface exists in the page.
                        // T-10.9 (P1-9): the listener forwards the session key with every
                        // challenge event — dispatchMessage rejects unkeyed abort events.
                        view.evaluateJavascript(legacyChallengeListenerScript(session.key), null)
                    }
                    // Fetch right away when the page loaded normally, wait for the clearance
                    // cookie when the loaded page was an auto-solving challenge.
                    val cleared = isCleared(request.url, prevClearance)
                    if (cleared) trace.clearanceEarned = true
                    if (cleared || !trace.challengeSeen) {
                        startFetch()
                    }
                }

                override fun onReceivedHttpError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    errorResponse: WebResourceResponse?,
                ) {
                    if (request?.isForMainFrame == true &&
                        errorResponse?.responseHeaders?.get("cf-mitigated") == "challenge"
                    ) {
                        trace.challengeSeen = true
                    }
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) e.loadedOrigin = null
                    if (request.isForMainFrame && !session.fetchStarted) {
                        session.fail("load error: ${error.description}")
                    }
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    // Not handling it kills the app, failing the fallback is enough
                    logcat(LogPriority.ERROR) {
                        "WebView renderer gone during webview fallback: url=${request.url}"
                    }
                    session.fail("webview renderer gone")
                    return true
                }
            }
        }

        mainHandler.post {
            // P4: if the call already timed out, abort cleanly BEFORE
            // claiming an engine — a late setup must not orphan one.
            if (!setupGate.tryStart()) return@post
            try {
                val e = obtainEngine(origin, userAgent) ?: run {
                    session.fail("no webview available")
                    return@post
                }
                engine = e
                e.lastUsed = System.currentTimeMillis()
                e.sessionRef.set(session)

                // T-10.7 (P1-2): a FRESH client on every fetch, even on a warm reused
                // engine — the old client's callbacks captured the PREVIOUS session and
                // request (with it, up to MAX_RESPONSE_BYTES of buffer) and could act on
                // them when the engine was reused without a navigation.
                installClient(e)
                if (!WebViewFallbackPolicy.isWarmReusable(e.loadedOrigin, e.webview.url, origin)) {
                    e.webview.loadUrl(challengeUrl, loadHeaders)
                    // If no clearance ever shows up (non-Cloudflare WAF) or the challenge takes
                    // too long, run the fetch anyway; its result tells the truth.
                    // T-10.8 (P1-3): the Runnable is kept in the Engine and cancelled in
                    // destroy()/startFetch so it cannot fire on a torn-down fetch.
                    val navTimeout = Runnable { startFetch() }
                    e.navTimeoutRunnable = navTimeout
                    mainHandler.postDelayed(navTimeout, NAV_MAX_WAIT_MS)
                } else {
                    // Warm pooled WebView on the same origin: skip the page load entirely
                    trace.warmEngine = true
                    startFetch()
                }
            } catch (t: Throwable) {
                logcat(LogPriority.WARN, t) { "WebView fallback setup failed for $host" }
                session.fail(t.message ?: "webview error")
            }
        }

        var result: Response? = null
        try {
            try {
                if (!session.latch.await(OP_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    // P4: mark the gate before returning, so a setup still
                    // queued on the main thread aborts instead of claiming
                    // an engine for this dead session.
                    setupGate.expire()
                }
            } catch (_: InterruptedException) {
                setupGate.expire()
                // The OkHttp thread was cancelled mid-wait: put the session in a controlled
                // failed state instead of propagating, and restore the interrupt flag so the
                // surrounding call stack still sees the cancellation.
                session.fail("interrupted")
                Thread.currentThread().interrupt()
            }
            result = assembleResponse(request, session, trace)
            // Registro del motor: what the session settled with — the controlled
            // failure text (null on a silent timeout) and whether the browser's
            // own answer was still a challenge page.
            trace.failureText = session.failed
            trace.bytesTransferred = session.receivedByteCount()
            trace.stillChallenged = result == null && session.headers["cf-mitigated"] == "challenge"
        } finally {
            // Every exit path (success, failure, timeout, interruption) releases the engine;
            // without this an interrupted await would leave it marked inUse forever.
            engine?.let { e ->
                // P3: enter RELEASING without publishing «free» — the engine
                // stays unclaimable until the pool/destroy decision below
                // runs under poolMutex. Only this fetch's own session is
                // cleared, never a newer owner's.
                e.ownership.beginRelease()
                e.sessionRef.compareAndSet(session, null)
                mainHandler.post {
                    // P2: only a true success feeds the warm pool — a substitute
                    // carrying a trigger code must not keep the engine warm.
                    val success = result != null &&
                        FallbackDeliveryPolicy.decide(
                            result.code,
                            WebViewFallbackPolicy.FALLBACK_CODES,
                        ) == FallbackDeliveryPolicy.Decision.DELIVER_SUCCESS
                    if (success && (recordActivation(host) || e.pooled)) {
                        if (!maybePool(origin, e)) {
                            destroyEngine(e, checkOutdated = false)
                        }
                    } else {
                        synchronized(poolMutex) {
                            if (pool[origin] === e) pool.remove(origin)
                            e.pooled = false
                        }
                        destroyEngine(e, checkOutdated = !success)
                    }
                }
            }
        }

        return result
    }

    private fun assembleResponse(
        request: Request,
        session: FetchSession,
        trace: FallbackAttemptTrace,
    ): Response? {
        val failed = session.failed
        if (failed != null) {
            logcat(LogPriority.INFO) { "WebView fallback did not complete: $failed" }
            return null
        }
        if (!session.done || session.status == 0) return null
        // If the browser itself still gets a challenge page, this host can't be helped here
        if (session.headers["cf-mitigated"] == "challenge") {
            logcat(LogPriority.INFO) { "WebView fallback still blocked by challenge" }
            return null
        }

        val contentType = session.headers["content-type"]
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { it.toMediaTypeOrNull() }.getOrNull() }
        val bytes = session.body() ?: return null

        val headers = Headers.Builder()
        // WEBVIEW-9: every header pair, repeats included; set-cookie is not forwarded
        // to the caller (decision C) but its discard is counted for telemetry.
        for ((name, value) in session.headerPairs()) {
            if (name == "set-cookie") trace.setCookieDropped++
            if (name in STRIPPED_RESPONSE_HEADERS) continue
            runCatching { headers.add(name, value) }
        }
        headers.add(FALLBACK_HEADER, "1")

        // WEBVIEW-9 (decision C): the substitute carries the real final URL after
        // redirects, even when it differs from the requested one.
        trace.finalUrl = session.finalUrl
        val finalRequest = session.finalUrl
            ?.let { runCatching { request.newBuilder().url(it).build() }.getOrNull() }
            ?: request

        return Response.Builder()
            .request(finalRequest)
            .protocol(Protocol.HTTP_1_1)
            .code(session.status)
            .message(session.statusText.take(64))
            .headers(headers.build())
            .body(bytes.toResponseBody(contentType))
            .build()
    }

    private fun buildFetchScript(
        request: Request,
        headersJson: JSONObject,
        bodyJson: JSONObject,
        sessionKey: String,
    ): String {
        val params = JSONObject()
        params.put("url", request.url.toString())
        params.put("method", request.method)
        params.put("headers", headersJson)
        params.put("k", sessionKey)
        for (key in bodyJson.keys()) params.put(key, bodyJson.get(key))
        return fetchScriptTemplate
            .replace("__PARAMS__", params.toString())
            .replace("__MAX_BYTES__", MAX_RESPONSE_BYTES.toString())
    }

    // endregion

    // region Engine pool

    private fun obtainEngine(origin: String, userAgent: String): Engine? {
        synchronized(poolMutex) {
            val pooled = pool[origin]
            // P3: only a pooled-free engine is claimable, and claiming is
            // atomic under poolMutex — a releasing engine is never handed out.
            if (
                pooled != null &&
                pooled.userAgent == userAgent &&
                System.currentTimeMillis() - pooled.lastUsed < POOL_TTL_MS &&
                pooled.ownership.tryClaim()
            ) {
                return pooled
            }
            if (pooled != null && pooled.ownership.destroy()) {
                pool.remove(origin)
                pooled.pooled = false
                pooled.destroy()
                pooled.cancelNavTimeout(mainHandler)
            }
        }
        return createEngine(origin, userAgent)?.also { it.ownership.tryClaim() }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createEngine(origin: String, userAgent: String): Engine? {
        if (!WebViewUtil.supportsWebView(context)) return null

        val sessionRef = AtomicReference<FetchSession?>(null)
        val useIsolatedWorld = WebViewFeature.isFeatureSupported(WebViewFeature.JS_INJECTION_IN_FRAME_AND_WORLD)

        // Hoisted so the catch can destroy a WebView whose registration threw halfway; a
        // leaked WebView keeps its native render process alive until finalization
        var created: WebView? = null
        return try {
            val webview = WebView(context)
            created = webview
            webview.setDefaultSettings()
            webview.setUserAgent(userAgent)
            val engine = Engine(
                webview = webview,
                sessionRef = sessionRef,
                useIsolatedWorld = useIsolatedWorld,
                listenerScriptHandler = null,
                userAgent = userAgent,
            )

            if (useIsolatedWorld) {
                val origins = setOf(origin)
                // The fetch script is executed with evaluateJavascript(), which runs in the
                // page's world. Registering the delivery bridge in the PAGE world keeps both
                // sides in the same execution context (an isolated world would leave the
                // script calling an undefined object). The per-session key carried by every
                // message, the main-frame check and the origin allowlist are what keep this
                // bridge safe to reach from page code.
                val pageWorld = WebViewCompat.getExecutionWorld(webview, JavaScriptExecutionWorld.PAGE_WORLD_NAME)
                WebViewCompat.addWebMessageListener(
                    webview,
                    BRIDGE_NAME,
                    origins,
                    pageWorld,
                ) { _, message, _, isMainFrame, _ ->
                    // P5: identify the origin — this delivery bridge lives in
                    // the page world, reachable by page scripts.
                    if (isMainFrame) {
                        dispatchMessage(engine, message.data, BridgeMessagePolicy.Origin.PAGE_WORLD)
                    }
                }
                // The challenge listener only forwards Cloudflare events; it stays in an
                // isolated world so page scripts can't reach the native side through it,
                // and posts through its own bridge there.
                val isolatedWorld = WebViewCompat.getExecutionWorld(webview, BRIDGE_NAME)
                WebViewCompat.addWebMessageListener(
                    webview,
                    CHALLENGE_BRIDGE_NAME,
                    origins,
                    isolatedWorld,
                ) { _, message, _, isMainFrame, _ ->
                    if (isMainFrame) {
                        dispatchMessage(engine, message.data, BridgeMessagePolicy.Origin.ISOLATED_WORLD)
                    }
                }
                engine.listenerScriptHandler = WebViewCompat.addJavaScriptOnEvent(
                    webview,
                    challengeListenerScript,
                    WebViewCompat.INJECTION_EVENT_DOCUMENT_START,
                    origins,
                    isolatedWorld,
                )
            } else {
                webview.addJavascriptInterface(
                    object {
                        @Suppress("unused")
                        @JavascriptInterface
                        fun postMessage(event: String) =
                            dispatchMessage(engine, event, BridgeMessagePolicy.Origin.LEGACY)
                    },
                    BRIDGE_NAME,
                )
            }

            engine
        } catch (t: Throwable) {
            logcat(LogPriority.WARN, t) { "Failed to create fallback WebView" }
            runCatching { created?.destroy() }
            null
        }
    }

    private fun dispatchMessage(engine: Engine, data: String?, origin: BridgeMessagePolicy.Origin) {
        if (data.isNullOrBlank()) return
        val session = engine.sessionRef.get() ?: return
        // P5: classify by data × session key × bridge origin. The keyed
        // legacy form «fail|<key>» now aborts (it used to fall through to
        // the fetch handler and get lost), and a bare «fail» forged by page
        // code through the delivery bridge never does.
        when (val decision = BridgeMessagePolicy.classify(data, session.key, origin)) {
            is BridgeMessagePolicy.Decision.Abort -> session.onChallengeAbort(decision.event)
            BridgeMessagePolicy.Decision.Ignore -> Unit
            BridgeMessagePolicy.Decision.Fetch -> session.onMessage(data)
        }
    }

    /**
     * P3: the pool decision, under poolMutex. Publishes the engine free
     * ([EngineOwnership.finishPool]) only once it is actually pooled;
     * returns false when the pool could not take it, so the caller destroys
     * it instead of leaving it releasing forever.
     */
    private fun maybePool(origin: String, engine: Engine): Boolean {
        val evicted = mutableListOf<Engine>()
        var pooled = false
        synchronized(poolMutex) {
            if (engine.pooled && pool[origin] === engine) {
                engine.lastUsed = System.currentTimeMillis()
                pooled = engine.ownership.finishPool()
            } else {
                pool[origin]?.let { existing ->
                    if (existing !== engine && existing.ownership.destroy()) {
                        pool.remove(origin)
                        existing.pooled = false
                        evicted.add(existing)
                    }
                }
                while (pool.size >= POOL_MAX) {
                    val lru = pool.entries.minByOrNull { it.value.lastUsed } ?: break
                    if (!lru.value.ownership.destroy()) break
                    pool.remove(lru.key)
                    lru.value.pooled = false
                    evicted.add(lru.value)
                }
                if (pool.size < POOL_MAX) {
                    engine.pooled = true
                    engine.lastUsed = System.currentTimeMillis()
                    pool[origin] = engine
                    pooled = engine.ownership.finishPool()
                    if (!pooled) {
                        pool.remove(origin)
                        engine.pooled = false
                    }
                }
            }
        }
        evicted.forEach {
            it.destroy()
            it.cancelNavTimeout(mainHandler)
        }
        return pooled
    }

    private fun evictIdleEngines() {
        val now = System.currentTimeMillis()
        val toDestroy = mutableListOf<Engine>()
        synchronized(poolMutex) {
            pool.entries.removeIf { (_, engine) ->
                // P3: only pooled-free engines evict; destroy() refuses an
                // engine in use or still releasing.
                if (now - engine.lastUsed > POOL_TTL_MS && engine.ownership.destroy()) {
                    engine.pooled = false
                    toDestroy.add(engine)
                    true
                } else {
                    false
                }
            }
        }
        toDestroy.forEach {
            it.destroy()
            it.cancelNavTimeout(mainHandler)
        }
    }

    private fun destroyEngine(engine: Engine, checkOutdated: Boolean) {
        // P3: terminal transition first; if it refuses, the engine was
        // already reused and this stale decision must not touch it.
        if (!engine.ownership.destroy()) return
        if (checkOutdated && runCatching { engine.webview.isOutdated() }.getOrDefault(false)) {
            runCatching { context.toast(MR.strings.information_webview_outdated, Toast.LENGTH_LONG) }
        }
        engine.destroy()
        engine.cancelNavTimeout(mainHandler)
    }

    private fun recordActivation(host: String): Boolean {
        val now = System.currentTimeMillis()
        val queue = activations.getOrPut(host) { ArrayDeque() }
        synchronized(queue) {
            while (queue.isNotEmpty() && now - queue.first() > WARM_WINDOW_MS) queue.removeFirst()
            queue.addLast(now)
            return queue.size >= WARM_THRESHOLD
        }
    }

    // endregion

    // region Request serialization

    private fun Request.toFetchHeadersJson(): JSONObject {
        val json = JSONObject()
        for (name in headers.names()) {
            val lowerName = name.lowercase()
            // The fetch runs in the page's world: forbidden headers would break it
            // and sensitive ones would hand the page Mihon's credentials.
            if (lowerName in FORBIDDEN_FETCH_HEADERS || lowerName in SENSITIVE_WEBVIEW_HEADERS) continue
            json.put(name, headers[name])
        }
        val body = body
        if (body is FormBody) {
            if (!json.has("Content-Type")) json.put("Content-Type", "application/x-www-form-urlencoded")
        } else if (body != null && !json.has("Content-Type")) {
            body.contentType()?.let { json.put("Content-Type", it.toString()) }
        }
        return json
    }

    /** Returns null when the request body can't be replayed through fetch. */
    private fun Request.toFetchBodyJson(): JSONObject? {
        val params = JSONObject()
        val body = body ?: return params

        return when (body) {
            is MultipartBody -> null
            is FormBody -> {
                val encoded = buildString {
                    for (i in 0 until body.size) {
                        if (isNotEmpty()) append('&')
                        append(body.encodedName(i))
                        append('=')
                        append(body.encodedValue(i))
                    }
                }
                params.put("body", encoded)
                params
            }
            else -> {
                if (body.isOneShot() || body.isDuplex()) return null
                val length = body.contentLength()
                if (length <= 0 || length > MAX_REQUEST_BODY_BYTES) return null
                try {
                    val buffer = Buffer()
                    body.writeTo(buffer)
                    params.put("bodyB64", Base64.encodeToString(buffer.readByteArray(), Base64.NO_WRAP))
                    params
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    // endregion

    // region Cloudflare helpers (same mechanics as CloudflareInterceptor)

    private fun clearance(url: HttpUrl): String? {
        return cookieManager.get(url).firstOrNull { it.name == "cf_clearance" }?.value
    }

    private fun isCleared(url: HttpUrl, previousClearance: String?): Boolean {
        val clearance = clearance(url)
        return !clearance.isNullOrBlank() && clearance != previousClearance
    }

    // An origin rule without a port only matches the scheme's default one
    private fun HttpUrl.origin(): String {
        return if (port == HttpUrl.defaultPort(scheme)) "$scheme://$host" else "$scheme://$host:$port"
    }

    // endregion

    // FetchSession lives in its own Android-free file so its protocol is unit-testable on
    // the JVM; see FetchSession.kt and FetchSessionProtocolTest.

    /**
     * Registro del motor: the facts of the attempt in flight. The WebView
     * callbacks (main thread) fill them while the attempt runs; [attemptFallback]
     * reads them once the attempt settles (OkHttp thread).
     */
    private class FallbackAttemptTrace {
        @Volatile var challengeSeen: Boolean = false

        @Volatile var clearanceEarned: Boolean = false

        @Volatile var warmEngine: Boolean = false

        @Volatile var stillChallenged: Boolean = false

        @Volatile var failureText: String? = null

        // WEBVIEW-9/10: set-cookie pairs stripped from the substitute, counted for telemetry.
        @Volatile var setCookieDropped: Int = 0

        @Volatile var finalUrl: String? = null

        @Volatile var bytesTransferred: Long = 0L
    }

    private class Engine(
        val webview: WebView,
        val sessionRef: AtomicReference<FetchSession?>,
        val useIsolatedWorld: Boolean,
        var listenerScriptHandler: ScriptHandler?,
        val userAgent: String,
        @Volatile var loadedOrigin: String? = null,
        @Volatile var pooled: Boolean = false,
        @Volatile var lastUsed: Long = 0L,
        // T-10.8 (P1-3): the pending NAV-max-wait timer, cancellable before it fires
        @Volatile var navTimeoutRunnable: Runnable? = null,
    ) {
        // P3: ownership state machine (fork-core); replaces the old inUse
        // flag that published «free» before the pool/destroy decision.
        val ownership = EngineOwnership()

        fun destroy() {
            try {
                webview.stopLoading()
            } catch (_: Throwable) {}
            try {
                if (useIsolatedWorld) {
                    // The delivery bridge lives in the page world; the challenge listener's
                    // bridge lives in the isolated world registered under its own name
                    WebViewCompat.removeWebMessageListener(
                        webview,
                        WebViewCompat.getExecutionWorld(webview, JavaScriptExecutionWorld.PAGE_WORLD_NAME),
                        BRIDGE_NAME,
                    )
                    WebViewCompat.removeWebMessageListener(
                        webview,
                        WebViewCompat.getExecutionWorld(webview, BRIDGE_NAME),
                        CHALLENGE_BRIDGE_NAME,
                    )
                } else {
                    webview.removeJavascriptInterface(BRIDGE_NAME)
                }
            } catch (_: Throwable) {}
            try {
                listenerScriptHandler?.remove()
            } catch (_: Throwable) {}
            try {
                webview.destroy()
            } catch (_: Throwable) {}
        }

        /** T-10.8 (P1-3): cancels the pending NAV-max-wait timer (outer handler). */
        fun cancelNavTimeout(handler: android.os.Handler) {
            navTimeoutRunnable?.let { handler.removeCallbacks(it) }
            navTimeoutRunnable = null
        }
    }
}

private const val BRIDGE_NAME = "mihonfix"
private const val FALLBACK_HEADER = "X-MihonFix-Webview-Fallback"

// How much of a successful response's body the challenge-page check may peek at:
// challenge signatures live in the page head, far below this bound.
private const val CHALLENGE_PEEK_BYTES = 16_384L
internal const val MAX_RESPONSE_BYTES = 25L * 1024 * 1024
private const val MAX_REQUEST_BODY_BYTES = 2L * 1024 * 1024

// 75 s (was 60), with NAV_MAX_WAIT_MS below: slower Cloudflare challenges in
// mass search need the extra seconds, as in the primary engine.
private const val OP_TIMEOUT_SECONDS = 75L

// Max time waiting for a challenge to auto-solve before running the fetch anyway
// (30 s, was 20)
private const val NAV_MAX_WAIT_MS = 30_000L

private const val WARM_WINDOW_MS = 10L * 60_000L
private const val WARM_THRESHOLD = 2
private const val POOL_TTL_MS = 2L * 60_000L
private const val POOL_MAX = 2
private const val POOL_SWEEP_INTERVAL_MS = 30_000L

// Hop-by-hop / transport-level headers that don't apply to the reassembled response
private val STRIPPED_RESPONSE_HEADERS = setOf(
    "content-encoding",
    "content-length",
    "transfer-encoding",
    "connection",
    "keep-alive",
    "set-cookie",
)

// Headers the fetch API forbids or that would contradict the browser's own identity
private val FORBIDDEN_FETCH_HEADERS = setOf(
    "user-agent", "cookie", "cookie2", "host", "content-length", "origin", "referer",
    "accept-encoding", "connection", "keep-alive", "transfer-encoding", "upgrade",
    "expect", "te", "trailer", "via", "date", "set-cookie", "proxy-connection",
)

// Runs in an isolated world while the delivery bridge lives in the page world, so this
// listener posts through its own isolated-world bridge instead of the fetch bridge.
private const val CHALLENGE_BRIDGE_NAME = "mihonfixchallenge"

private val challengeListenerScript = """
    addEventListener("message", ({data}) => {
        if (data?.source === "cloudflare-challenge") {
            mihonfixchallenge?.postMessage(data.event);
        }
    })
""".trimIndent()

// Legacy addJavascriptInterface route: the only native object in the page is mihonfix.
// T-10.9 (P1-9): challenge events carry the session key so dispatchMessage can tell a
// real Cloudflare abort from any iframe shouting "fail" through the shared interface.
private fun legacyChallengeListenerScript(sessionKey: String) = """
    addEventListener("message", ({data}) => {
        if (data?.source === "cloudflare-challenge") {
            mihonfix?.postMessage(data.event + "|" + "$sessionKey");
        }
    })
""".trimIndent()

private val fetchScriptTemplate = """
    (function() {
        var P = __PARAMS__;
        (async function() {
            try {
                var send = function(o) { mihonfix.postMessage(JSON.stringify(o)); };
                var init = {
                    method: P.method,
                    credentials: "include",
                    redirect: "follow",
                    headers: P.headers || {}
                };
                if (P.bodyB64) {
                    // atob returns a binary string; convert each char through its char code so
                    // every byte survives (Uint8Array.from() alone maps letters to 0)
                    var s = atob(P.bodyB64);
                    var bytes = new Uint8Array(s.length);
                    for (var i = 0; i < s.length; i++) bytes[i] = s.charCodeAt(i);
                    init.body = bytes;
                } else if (P.body !== null && P.body !== undefined) {
                    init.body = P.body;
                }
                var resp = await fetch(P.url, init);
                var h = [];
                resp.headers.forEach(function(v, k) { if (k !== "set-cookie") h.push([k, v]); });
                if (resp.headers.getSetCookie) {
                    resp.headers.getSetCookie().forEach(function(v) { h.push(["set-cookie", v]); });
                }
                send({ t: "head", k: P.k, s: resp.status, m: resp.statusText || "", u: resp.url, h: h });
                if (!resp.body) {
                    send({ t: "end", k: P.k });
                    return;
                }
                var reader = resp.body.getReader();
                var total = 0;
                for (;;) {
                    var chunk = await reader.read();
                    if (chunk.done) break;
                    total += chunk.value.byteLength;
                    if (total > __MAX_BYTES__) {
                        try { reader.cancel(); } catch (e) {}
                        send({ t: "err", k: P.k, m: "response too large" });
                        return;
                    }
                    var bin = "";
                    var CH = 0x8000;
                    for (var i = 0; i < chunk.value.length; i += CH) {
                        bin += String.fromCharCode.apply(null, chunk.value.subarray(i, Math.min(i + CH, chunk.value.length)));
                    }
                    send({ t: "data", k: P.k, b: btoa(bin) });
                }
                send({ t: "end", k: P.k });
            } catch (e) {
                mihonfix.postMessage(JSON.stringify({ t: "err", k: P.k, m: String(e && e.message ? e.message : e) }));
            }
        })();
    })();
""".trimIndent()
