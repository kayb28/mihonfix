package mihon.feature.census

import android.graphics.Bitmap
import android.graphics.Canvas
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import fork.core.census.SourceCensusClass
import fork.core.census.SourceCensusPolicy
import fork.core.census.SourceCensusProbe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

/** What the census loop asks of the browser view: load one URL and report what it found. */
fun interface CensusProbeDriver {
    suspend fun probe(url: String): SourceCensusProbe

    suspend fun captureScreenshot(): ByteArray? = null
}

/**
 * The WebView half of the census (censo de fuentes, owner's order 2026-12-21): loads
 * each source's home page in a real browser view — JavaScript on, cookies on, this
 * phone's connection — and reads back the signals [SourceCensusPolicy] judges.
 *
 * Before each load the view must confirm a reset to about:blank (retrying up to
 * [RESET_ATTEMPTS] times per probe before counting a failure); three consecutive
 * burned probes mark the view as stuck so remaining probes fail fast. A load only
 * accepts finish callbacks belonging to this probe's navigation chain, and extracted
 * URLs are verified against that chain (retrying once on contamination).
 *
 * A load ends in one of three ways: the main-frame error callback (the raw error text
 * is the result), the settle window expiring (a timeout), or a page whose extracted
 * signals no longer classify as a challenge. Challenge pages get the whole settle
 * window because in a real WebView they usually lift on their own within seconds;
 * one that still stands at the end is reported as DESAFIO by the policy, never as
 * dead. All WebView work runs on the main thread, as WebView requires.
 */
@Suppress("SetJavaScriptEnabled")
class CensusWebViewDriver(
    private val webView: WebView,
    userAgent: String,
) : CensusProbeDriver {

    private var consecutiveResetFailures = 0
    private var viewStuck = false

    init {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            userAgentString = userAgent
        }
        CookieManager.getInstance().setAcceptCookie(true)
    }

    override suspend fun probe(url: String): SourceCensusProbe = withContext(Dispatchers.Main) {
        if (viewStuck) return@withContext stuckProbe(url)
        try {
            when (val first = probeOnce(url)) {
                is ProbeAttempt.Done -> first.probe
                is ProbeAttempt.Contaminated -> {
                    if (viewStuck) return@withContext stuckProbe(url)
                    when (val retry = probeOnce(url)) {
                        is ProbeAttempt.Done -> retry.probe
                        is ProbeAttempt.Contaminated -> contaminatedProbe(url, retry.foreignHost)
                    }
                }
            }
        } catch (e: CancellationException) {
            webView.stopLoading()
            throw e
        }
    }

    override suspend fun captureScreenshot(): ByteArray? = withContext(Dispatchers.Main) {
        try {
            val width = webView.width
            val height = webView.height
            if (width <= 0 || height <= 0) return@withContext null
            val full = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            var scaled: Bitmap? = null
            try {
                webView.draw(Canvas(full))
                val target = if (width > SCREENSHOT_MAX_WIDTH) {
                    val targetHeight = (height.toLong() * SCREENSHOT_MAX_WIDTH / width).toInt().coerceAtLeast(1)
                    scaled = Bitmap.createScaledBitmap(full, SCREENSHOT_MAX_WIDTH, targetHeight, true)
                    scaled
                } else {
                    full
                }
                val out = ByteArrayOutputStream()
                if (!target.compress(Bitmap.CompressFormat.JPEG, SCREENSHOT_JPEG_QUALITY, out)) {
                    return@withContext null
                }
                out.toByteArray()
            } finally {
                scaled?.takeIf { it !== full }?.recycle()
                full.recycle()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun probeOnce(url: String): ProbeAttempt {
        var resetConfirmed = false
        for (attempt in 1..RESET_ATTEMPTS) {
            if (resetToBlank()) {
                resetConfirmed = true
                break
            }
            if (attempt < RESET_ATTEMPTS) {
                delay(RESET_RETRY_DELAY_MS)
            }
        }
        if (resetConfirmed) {
            consecutiveResetFailures = 0
        } else {
            consecutiveResetFailures++
            if (consecutiveResetFailures >= MAX_RESET_FAILURES) {
                viewStuck = true
            }
            return ProbeAttempt.Done(
                if (viewStuck) stuckProbe(url) else resetFailedProbe(url),
            )
        }
        return loadAndExtract(url)
    }

    private suspend fun resetToBlank(): Boolean {
        val blankFinished = CompletableDeferred<Unit>()
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, finishedUrl: String) {
                if (finishedUrl.trim().equals(BLANK_URL, ignoreCase = true) && !blankFinished.isCompleted) {
                    blankFinished.complete(Unit)
                }
            }
        }
        webView.stopLoading()
        webView.loadUrl(BLANK_URL)
        val confirmed = withTimeoutOrNull(RESET_TIMEOUT_MS) { blankFinished.await() } != null
        if (!confirmed) {
            webView.stopLoading()
        }
        return confirmed
    }

    private suspend fun loadAndExtract(url: String): ProbeAttempt {
        val requestedHost = hostOf(url)
        val probeHosts: MutableSet<String> = ConcurrentHashMap.newKeySet()
        if (!isBlankOrInternal(url) && requestedHost.isNotBlank()) {
            probeHosts.add(requestedHost)
        }
        var probeStarted = false
        var sawRequestedRequest = false
        val finished = CompletableDeferred<Unit>()
        val errored = CompletableDeferred<String>()
        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest,
            ): WebResourceResponse? {
                if (request.isForMainFrame) {
                    val reqUrl = request.url.toString()
                    if (!isBlankOrInternal(reqUrl)) {
                        val host = hostOf(reqUrl)
                        if (host == requestedHost) {
                            sawRequestedRequest = true
                        } else if (sawRequestedRequest && request.isRedirect && host.isNotBlank()) {
                            probeHosts.add(host)
                        }
                    }
                }
                return null
            }

            override fun onPageStarted(view: WebView, startedUrl: String, favicon: Bitmap?) {
                if (isBlankOrInternal(startedUrl)) return
                val host = hostOf(startedUrl)
                if (host.isBlank()) return
                if (!probeStarted) {
                    if (host in probeHosts) {
                        probeStarted = true
                        probeHosts.add(host)
                    }
                } else {
                    probeHosts.add(host)
                }
            }

            override fun onPageFinished(view: WebView, finishedUrl: String) {
                if (!probeStarted || isBlankOrInternal(finishedUrl)) return
                val host = hostOf(finishedUrl)
                if (host in probeHosts && !finished.isCompleted) {
                    finished.complete(Unit)
                }
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError,
            ) {
                // ERR_ABORTED (-3) is a navigation being replaced (a redirect the page
                // started itself), not a failure: its replacement reports separately.
                if (request.isForMainFrame && error.errorCode != ERROR_ABORTED && !errored.isCompleted) {
                    val reqHost = hostOf(request.url.toString())
                    if (reqHost == requestedHost || reqHost in probeHosts) {
                        errored.complete("${error.errorCode} ${error.description}")
                    }
                }
            }
        }
        webView.loadUrl(url)
        val first = withTimeoutOrNull(LOAD_TIMEOUT_MS) {
            select {
                finished.onAwait { true to null }
                errored.onAwait { false to it }
            }
        }
        return when {
            first == null -> {
                webView.stopLoading()
                val safeUrl = allowedViewUrl(probeHosts)
                val safeTitle = if (safeUrl != null) webView.title else null
                ProbeAttempt.Done(
                    SourceCensusProbe(
                        requestedUrl = url,
                        finalUrl = safeUrl,
                        title = safeTitle,
                        timedOut = true,
                    ),
                )
            }
            first.first -> settle(url, probeHosts)
            else -> {
                // An error won the race, but some sites error on a sub-navigation and
                // still land: give the finish a short grace before believing it.
                val recovered = withTimeoutOrNull(ERROR_GRACE_MS) { finished.await() } != null
                if (recovered) {
                    settle(url, probeHosts)
                } else {
                    ProbeAttempt.Done(
                        SourceCensusProbe(
                            requestedUrl = url,
                            finalUrl = allowedViewUrl(probeHosts),
                            errorMessage = first.second,
                        ),
                    )
                }
            }
        }
    }

    /**
     * Polls the page's signals until they stop looking like a challenge or the settle
     * window closes; the last extracted probe is the result either way.
     */
    private suspend fun settle(url: String, allowedHosts: Set<String>): ProbeAttempt {
        val deadline = System.nanoTime() + SETTLE_WINDOW_MS * 1_000_000
        var result = extract(url, allowedHosts)
        while (result is ExtractResult.Ok &&
            SourceCensusPolicy.classify(result.probe) == SourceCensusClass.DESAFIO &&
            System.nanoTime() < deadline
        ) {
            delay(SETTLE_POLL_MS)
            result = extract(url, allowedHosts)
        }
        return when (result) {
            is ExtractResult.Ok -> ProbeAttempt.Done(result.probe)
            is ExtractResult.Contaminated -> ProbeAttempt.Contaminated(result.foreignHost)
        }
    }

    private suspend fun extract(url: String, allowedHosts: Set<String>): ExtractResult {
        // A page mid-navigation may never answer evaluateJavascript: bound the wait
        // and fall back to whatever the view itself reports (URL, title).
        val raw = withTimeoutOrNull(EXTRACT_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                webView.evaluateJavascript(PROBE_SCRIPT) { value ->
                    if (continuation.isActive) continuation.resume(value)
                }
            }
        }
        val probe = parseSignals(url, raw)
        val foreignHost = foreignHostOf(probe.finalUrl, webView.url, allowedHosts)
        return if (foreignHost != null) {
            ExtractResult.Contaminated(foreignHost)
        } else {
            ExtractResult.Ok(probe)
        }
    }

    private fun parseSignals(url: String, raw: String?): SourceCensusProbe {
        if (raw == null || raw == "null") return SourceCensusProbe(requestedUrl = url, finalUrl = webView.url)
        return try {
            // evaluateJavascript JSON-encodes the returned string once more: unwrap it.
            val json = JSONObject(JSONArray("[$raw]").getString(0))
            SourceCensusProbe(
                requestedUrl = url,
                finalUrl = json.optString("href").ifBlank { webView.url },
                title = json.optString("title").ifBlank { null },
                theme = json.optString("theme").takeIf { it.isNotBlank() && it != "null" },
                visibleText = json.optString("text").ifBlank { null },
            )
        } catch (e: Exception) {
            SourceCensusProbe(requestedUrl = url, finalUrl = webView.url, title = webView.title)
        }
    }

    private fun allowedViewUrl(allowedHosts: Set<String>): String? {
        return webView.url?.takeIf { !isBlankOrInternal(it) && hostOf(it) in allowedHosts }
    }

    private fun foreignHostOf(
        probeUrl: String?,
        viewUrl: String?,
        allowedHosts: Set<String>,
    ): String? {
        val candidates = listOfNotNull(
            probeUrl?.takeIf { it.isNotBlank() },
            viewUrl?.takeIf { it.isNotBlank() },
        )
        if (candidates.isEmpty()) return "vacía"
        for (candidate in candidates) {
            if (isBlankOrInternal(candidate)) return candidate.lowercase()
            val host = hostOf(candidate)
            if (host.isBlank() || host !in allowedHosts) return host.ifBlank { candidate }
        }
        return null
    }

    private fun isBlankOrInternal(url: String?): Boolean {
        if (url.isNullOrBlank()) return true
        val lower = url.lowercase()
        return lower == BLANK_URL ||
            lower.startsWith("about:") ||
            lower.startsWith("chrome-error://") ||
            lower.startsWith("data:")
    }

    private fun hostOf(url: String): String {
        val withoutScheme = url.substringAfter("://", url)
        val authority = withoutScheme
            .substringBefore("/")
            .substringBefore("?")
            .substringBefore("#")
            .substringBefore(":")
            .lowercase()
        return authority.removePrefix("www.")
    }

    private fun resetFailedProbe(url: String): SourceCensusProbe = SourceCensusProbe(
        requestedUrl = url,
        finalUrl = null,
        errorMessage = null,
        instrumentError = "no se pudo reiniciar la vista a about:blank",
    )

    private fun stuckProbe(url: String): SourceCensusProbe = SourceCensusProbe(
        requestedUrl = url,
        finalUrl = null,
        errorMessage = null,
        instrumentError = "vista atascada: about:blank no se confirmó $MAX_RESET_FAILURES sondas seguidas",
    )

    private fun contaminatedProbe(url: String, foreignHost: String): SourceCensusProbe = SourceCensusProbe(
        requestedUrl = url,
        finalUrl = null,
        title = null,
        theme = null,
        visibleText = null,
        errorMessage = null,
        instrumentError = "la vista no llegó a la página pedida; mostraba $foreignHost",
    )

    private sealed interface ProbeAttempt {
        data class Done(val probe: SourceCensusProbe) : ProbeAttempt
        data class Contaminated(val foreignHost: String) : ProbeAttempt
    }

    private sealed interface ExtractResult {
        data class Ok(val probe: SourceCensusProbe) : ExtractResult
        data class Contaminated(val foreignHost: String) : ExtractResult
    }

    companion object {
        /** Target URL used to confirm the view is blank before each probe. */
        private const val BLANK_URL = "about:blank"

        /** Ceiling for confirming the about:blank reset before loading a target URL. */
        private const val RESET_TIMEOUT_MS = 5_000L

        /** Delay between about:blank reset retry attempts inside a single probe. */
        private const val RESET_RETRY_DELAY_MS = 1_500L

        /** Total about:blank reset attempts per probe before burning the probe. */
        private const val RESET_ATTEMPTS = 3

        /** Consecutive unconfirmed resets after which the view is marked stuck. */
        private const val MAX_RESET_FAILURES = 3

        /** Ceiling for the first page-finished signal (or the main-frame error). */
        private const val LOAD_TIMEOUT_MS = 25_000L

        /** Extra window for a challenge page to lift on its own after loading. */
        private const val SETTLE_WINDOW_MS = 15_000L

        private const val SETTLE_POLL_MS = 2_000L

        /** Ceiling for one evaluateJavascript round-trip before falling back to view data. */
        private const val EXTRACT_TIMEOUT_MS = 5_000L

        /** Grace for a page to still finish after its main-frame error won the race. */
        private const val ERROR_GRACE_MS = 3_000L

        /** WebResourceError code for a load aborted by a replacement navigation. */
        private const val ERROR_ABORTED = -3

        /** Max screenshot width in pixels; taller/wider captures scale down preserving aspect. */
        private const val SCREENSHOT_MAX_WIDTH = 540

        /** JPEG quality for saved census screenshots. */
        private const val SCREENSHOT_JPEG_QUALITY = 70

        /**
         * Reads the page's identity and construction: final URL, title, the WordPress
         * theme name when a /wp-content/themes/ asset is linked, and the first visible
         * text (parked and betting pages announce themselves there).
         */
        private const val PROBE_SCRIPT = """
            (function() {
              var theme = null;
              var nodes = document.querySelectorAll('link[href], script[src]');
              for (var i = 0; i < nodes.length; i++) {
                var v = nodes[i].getAttribute('href') || nodes[i].getAttribute('src') || '';
                var m = v.match(/\/wp-content\/themes\/([a-zA-Z0-9_-]+)/);
                if (m) { theme = m[1]; break; }
              }
              var text = document.body ? (document.body.innerText || '') : '';
              return JSON.stringify({
                href: location.href,
                title: document.title || '',
                theme: theme,
                text: text.substring(0, 400)
              });
            })()
        """
    }
}
