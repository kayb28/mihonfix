package mihon.feature.census

import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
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
import kotlin.coroutines.resume

/** What the census loop asks of the browser view: load one URL and report what it found. */
fun interface CensusProbeDriver {
    suspend fun probe(url: String): SourceCensusProbe
}

/**
 * The WebView half of the census (censo de fuentes, owner's order 2026-12-21): loads
 * each source's home page in a real browser view — JavaScript on, cookies on, this
 * phone's connection — and reads back the signals [SourceCensusPolicy] judges.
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

    init {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            userAgentString = userAgent
        }
        CookieManager.getInstance().setAcceptCookie(true)
    }

    override suspend fun probe(url: String): SourceCensusProbe = withContext(Dispatchers.Main) {
        try {
            loadAndExtract(url)
        } catch (e: CancellationException) {
            webView.stopLoading()
            throw e
        }
    }

    private suspend fun loadAndExtract(url: String): SourceCensusProbe {
        val finished = CompletableDeferred<Unit>()
        val errored = CompletableDeferred<String>()
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, finishedUrl: String) {
                if (!finished.isCompleted) finished.complete(Unit)
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError,
            ) {
                // ERR_ABORTED (-3) is a navigation being replaced (a redirect the page
                // started itself), not a failure: its replacement reports separately.
                if (request.isForMainFrame && error.errorCode != ERROR_ABORTED && !errored.isCompleted) {
                    errored.complete("${error.errorCode} ${error.description}")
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
                SourceCensusProbe(
                    requestedUrl = url,
                    finalUrl = webView.url,
                    title = webView.title,
                    timedOut = true,
                )
            }
            first.first -> settle(url)
            else -> {
                // An error won the race, but some sites error on a sub-navigation and
                // still land: give the finish a short grace before believing it.
                val recovered = withTimeoutOrNull(ERROR_GRACE_MS) { finished.await() } != null
                if (recovered) {
                    settle(url)
                } else {
                    SourceCensusProbe(requestedUrl = url, finalUrl = webView.url, errorMessage = first.second)
                }
            }
        }
    }

    /**
     * Polls the page's signals until they stop looking like a challenge or the settle
     * window closes; the last extracted probe is the result either way.
     */
    private suspend fun settle(url: String): SourceCensusProbe {
        val deadline = System.nanoTime() + SETTLE_WINDOW_MS * 1_000_000
        var probe = extract(url)
        while (SourceCensusPolicy.classify(probe) == SourceCensusClass.DESAFIO &&
            System.nanoTime() < deadline
        ) {
            delay(SETTLE_POLL_MS)
            probe = extract(url)
        }
        return probe
    }

    private suspend fun extract(url: String): SourceCensusProbe {
        // A page mid-navigation may never answer evaluateJavascript: bound the wait
        // and fall back to whatever the view itself reports (URL, title).
        val raw = withTimeoutOrNull(EXTRACT_TIMEOUT_MS) {
            suspendCancellableCoroutine { continuation ->
                webView.evaluateJavascript(PROBE_SCRIPT) { value ->
                    if (continuation.isActive) continuation.resume(value)
                }
            }
        }
        return parseSignals(url, raw)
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

    companion object {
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
