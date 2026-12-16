package fork.core.search

/**
 * Segunda pasada tranquila: which first-pass search failures earn ONE calm retry once
 * the mass search settles. The owner's evidence (source probe rounds + his captures,
 * 2026-12-16): sources that answer fine when called on their own die inside the real
 * search with crowd failures — the anti-bot solver giving up, waits timing out — while
 * genuinely dead sources fail the same way alone or in the crowd. Only the crowd
 * failures are rescuable; retrying a dead domain, a gone link or a broken parser in
 * calm conditions buys nothing.
 *
 * The classifier reads the failure's class name and message (the search layer only
 * holds a [Throwable]):
 *  - the fork's own Cloudflare bypass exception (it carries no message);
 *  - a socket timeout (the request starved in the crowd's queues);
 *  - any failure whose message names Cloudflare (the extensions' bypass helper
 *    reports «Fallo al evitar Cloudflare» / "Failed to bypass Cloudflare");
 *  - the WebView wait expiring ("Timed out waiting for WebView after 20s", thrown by
 *    the extensions' WebView machinery when every solver is busy).
 * Everything else — HTTP errors, DNS failures, parse errors, extension bugs — is NOT
 * rescuable and keeps its first-pass verdict.
 */
object SearchRescuePolicy {

    fun isRescuable(errorClassName: String, errorMessage: String?): Boolean {
        if (errorClassName.endsWith("CloudflareBypassException")) return true
        if (errorClassName.endsWith("SocketTimeoutException")) return true
        val message = errorMessage.orEmpty()
        if (message.contains("cloudflare", ignoreCase = true)) return true
        if (message.contains("waiting for WebView", ignoreCase = true)) return true
        return false
    }
}
