package eu.kanade.tachiyomi.extension.es.emperorscan.imperiomanhwa

import android.annotation.SuppressLint
import android.app.Application
import android.graphics.Bitmap
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.IOException
import java.security.SecureRandom
import kotlin.time.Duration.Companion.seconds

/**
 * Headless-WebView executor for `assets/reader.js`.
 *
 * The site's reader pages (`/manga/<slug>/<chapterId>/`) ship a Cloudflare
 * Turnstile-gated image manifest. The site's own reader module (loaded from
 * `/build/assets/reader.<hash>.js` via `<script type=module>`) knows how to
 * decrypt it, but expects a browser context with `window.turnstile`
 * available.
 *
 * Execution model (mirrors the upstream APK):
 *   1. Load an empty HTML document in a headless WebView whose base URL is
 *      the site, so the dynamic `import()` of the reader module resolves.
 *      The caller has already pinned the module URL to https on the site
 *      host; navigations away from that host are blocked here.
 *   2. `window.turnstile` is shimmed inside reader.js: with a cached token
 *      the challenge auto-solves; without one the challenge is surfaced
 *      back to Kotlin through the [ReaderResult] (the extension has no
 *      token source of its own — see ImperioManhwa.pageListParse).
 *   3. `await import(entryUrl)` → `openReader(...)` → `fetchManifest(...)`.
 *   4. The result is postMessage'd back over a
 *      [WebViewCompat.addWebMessageListener] bridge restricted to the site
 *      origin. There is deliberately NO `addJavascriptInterface` fallback:
 *      that bridge is exposed to every origin the WebView touches, so on
 *      WebViews without the message-listener feature the reader fails with
 *      a clear error instead of widening the surface.
 *
 * Upstream wraps failures in IOException; `execute` does the same so the
 * parse pipeline reports meaningful errors to the user.
 */
class WebViewReader(private val baseUrl: String) {

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun execute(input: ReaderInput, timeoutSeconds: Long = 30L): ReaderResult =
        withContext(Dispatchers.Main) {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                throw IOException("WebView too old for the reader bridge (no WebMessageListener)")
            }

            val response = CompletableDeferred<ReaderResult>()

            // Unguessable, always a valid JS identifier. The previous name
            // derived from input.hashCode() produced `r-1a2b` for negative
            // hashes — a syntax error that silently burned the full timeout
            // on roughly half of all chapters.
            val bridgeName = "r" + ByteArray(16)
                .also { SecureRandom().nextBytes(it) }
                .joinToString("") { "%02x".format(it) }
            val bootstrap = buildBootstrapScript(input, bridgeName)
            val siteHost = baseUrl.substringAfter("://").substringBefore('/').substringBefore(':')

            val app = Injekt.get<Application>()
            val webView = WebView(app).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.useWideViewPort = false
                settings.loadWithOverviewMode = false
                webViewClient = object : WebViewClient() {
                    // The bootstrap document is the only navigation allowed;
                    // anything the imported module tries to navigate to on
                    // another host is dropped.
                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: WebResourceRequest,
                    ): Boolean {
                        val host = request.url.host ?: return true
                        return host != siteHost && host != "www.$siteHost"
                    }

                    override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) = Unit

                    override fun onReceivedError(
                        view: WebView,
                        request: WebResourceRequest,
                        error: WebResourceError,
                    ) {
                        if (request.isForMainFrame) {
                            response.complete(
                                ReaderResult(error = "Reader page failed to load (${error.errorCode})"),
                            )
                        }
                    }

                    override fun onReceivedHttpError(
                        view: WebView,
                        request: WebResourceRequest,
                        errorResponse: WebResourceResponse,
                    ) {
                        if (request.isForMainFrame) {
                            response.complete(
                                ReaderResult(error = "Reader page HTTP ${errorResponse.statusCode}"),
                            )
                        }
                    }
                }
            }

            try {
                WebViewCompat.addWebMessageListener(
                    webView,
                    bridgeName,
                    setOf(baseUrl),
                ) { _, message, _, _, _ ->
                    val payload = message.data.orEmpty()
                    val result = runCatching {
                        ImperioManhwa.json.decodeFromString(ReaderResult.serializer(), payload)
                    }.getOrElse {
                        // Never echo the payload: it may carry signed URLs.
                        ReaderResult(error = "Reader reply was not valid (${payload.length} chars)")
                    }
                    // A shapeless reply (neither pages nor error) does not
                    // win over the real one; keep waiting for it/timeout.
                    if (result.pages != null || result.error != null) {
                        response.complete(result)
                    }
                }
                webView.loadDataWithBaseURL(baseUrl, bootstrap, "text/html", "UTF-8", null)
                withTimeout(timeoutSeconds.seconds) { response.await() }
            } catch (e: TimeoutCancellationException) {
                ReaderResult(error = "Reader WebView timed out after $timeoutSeconds s")
            } finally {
                runCatching { WebViewCompat.removeWebMessageListener(webView, bridgeName) }
                webView.destroy()
            }
        }

    /**
     * Builds the bootstrap HTML document. Inside a `<script type=module>`:
     *
     *   1. `reader.js` (an async arrow function taking the input) is read
     *      from assets and invoked with the serialized [ReaderInput].
     *   2. On success the pages array is posted back as
     *      `{ pages: [...] }`; on failure as
     *      `{ error, sitekey, action, cdata }` (matching the upstream
     *      reader.js postMessage contract).
     *
     * Server-controlled JSON is escaped so a `</script>` inside it cannot
     * break out of the module element.
     */
    private fun buildBootstrapScript(input: ReaderInput, bridgeName: String): String {
        val readerJs = javaClass.classLoader!!
            .getResourceAsStream("assets/reader.js")
            ?.bufferedReader()
            ?.use { it.readText() }
            ?: throw IOException("Missing asset: assets/reader.js")

        val inputJson = ImperioManhwa.json.encodeToString(ReaderInput.serializer(), input)
            .replace("</", "<\\/")
            .replace("\u2028", "\\u2028")
            .replace("\u2029", "\\u2029")

        val invocation = """
            (async () => {
                try {
                    const fn = $readerJs;
                    const input = $inputJson;
                    const pages = await fn(input);
                    $bridgeName.postMessage(JSON.stringify({ pages }));
                } catch (e) {
                    $bridgeName.postMessage(JSON.stringify({
                        error: String(e),
                        sitekey: e?.sitekey ?? null,
                        action: e?.action ?? null,
                        cdata: e?.cdata ?? null,
                    }));
                }
            })();
        """.trimIndent()

        return """
            <!doctype html>
            <html lang="es">
            <head><meta charset="utf-8"><title>Reader</title></head>
            <body>
                <script type="module">
                    $invocation
                </script>
            </body>
            </html>
        """.trimIndent()
    }
}
